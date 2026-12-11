/*
 * Copyright 2009-2024 University of Hildesheim, Software Systems Engineering
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package net.ssehub.easy.dslCore.ui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceDelta;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.QualifiedName;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.xtext.resource.IResourceServiceProvider;
import org.eclipse.xtext.ui.MarkerTypes;
import org.eclipse.xtext.ui.tasks.TaskMarkerContributor;
import org.eclipse.xtext.ui.tasks.TaskMarkerTypeProvider;
import org.eclipse.xtext.ui.validation.IResourceUIValidatorExtension;
import org.eclipse.xtext.validation.CheckMode;

import net.ssehub.easy.basics.logger.EASyLoggerFactory;
import net.ssehub.easy.basics.logger.EASyLoggerFactory.EASyLogger;
import net.ssehub.easy.dslCore.BundleId;
import net.ssehub.easy.dslCore.ModelUtility;
import net.ssehub.easy.dslCore.TranslationResult;
import net.ssehub.easy.dslCore.ui.Activator.ModelReloader;
import net.ssehub.easy.dslCore.validation.ValidationUtils;
import net.ssehub.easy.dslCore.validation.ValidationUtils.ValidationMode;

import static net.ssehub.easy.dslCore.validation.ValidationUtils.excludeBinTarget;
import static net.ssehub.easy.dslCore.validation.ValidationUtils.isInPath;

/**
 * Updates validation and task markers for EASy models using the Eclipse resource delta.
 *
 * @author Holger Eichelberger
 */
@SuppressWarnings("restriction")
public class Builder extends IncrementalProjectBuilder {

    public static final EASyLogger LOG = EASyLoggerFactory.INSTANCE.getLogger(Builder.class, BundleId.ID);
    public static final String BUILDER_ID = "de.uni_hildesheim.sse.EASy-Producer.Builder";
    public static final String VALIDATION_MARKER = Activator.PLUGIN_ID + ".validation";

    private static final int CHANGED_FILES = -1;
    private static final int VTL_ORDER = 1;
    private static final int VIL_ORDER = 2;
    private static final int IVML_ORDER = 3;
    private static final int CONTENT_CHANGES = IResourceDelta.CONTENT | IResourceDelta.ENCODING
        | IResourceDelta.REPLACED;

    private boolean isEnabled(Map<String, String> args, String key, boolean dflt) {
        boolean enabled = dflt;
        String tmp = System.getProperty(key);
        if (tmp != null) {
            enabled |= Boolean.valueOf(tmp);
        }
        if (args != null && args.containsKey(key)) {
            enabled |= Boolean.valueOf(args.get(key));
        }
        QualifiedName qn = new QualifiedName("net.ssehub.easy", key);
        try {
            String value = getProject().getPersistentProperty(qn);
            if (null != value) {
                enabled |= Boolean.valueOf(value);
            }
        } catch (CoreException e) {
            ILog.get().info("Cannot load persistent property for " + key + ":" + e.getMessage());
        }
        return enabled;
    }

    @Override
    protected IProject[] build(int kind, Map<String, String> args, IProgressMonitor monitor) throws CoreException {
        boolean execute = true;
        if (kind == FULL_BUILD) {
            execute = isEnabled(args, "easy.builder.full", true);
        } else if (kind == INCREMENTAL_BUILD || kind == AUTO_BUILD) {
            execute = isEnabled(args, "easy.builder.incremental", true);
        }
        if (execute) {
            updateMarkers(kind == FULL_BUILD ? null : getDelta(getProject()), monitor);
        }
        return null;
    }

    @Override
    protected void clean(IProgressMonitor monitor) throws CoreException {
        SubMonitor progress = SubMonitor.convert(monitor);
        for (IFile file : collectProjectFiles(Integer.MAX_VALUE, getUtilities(), progress)) {
            progress.checkCanceled();
            file.deleteMarkers(VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
            file.deleteMarkers(MarkerTypes.ANY_VALIDATION, true, IResource.DEPTH_ZERO);
            file.deleteMarkers(TaskMarkerTypeProvider.XTEXT_TASK_TYPE, true, IResource.DEPTH_ZERO);
        }
    }

    private Map<String, ModelUtility<?, ?>> getUtilities() {
        Map<String, ModelUtility<?, ?>> utilities = new HashMap<>();
        ModelUtility.instances().forEach(utility -> utilities.put(utility.getExtension(), utility));
        return utilities;
    }

    private void updateMarkers(IResourceDelta delta, IProgressMonitor monitor) throws CoreException {
        SubMonitor progress = SubMonitor.convert(monitor, "Updating EASy markers", 3);
        Map<String, ModelUtility<?, ?>> utilities = getUtilities();

        List<IFile> changedFiles = new ArrayList<>();
        boolean fullBuild = delta == null || (delta.getFlags() & IResourceDelta.OPEN) != 0;
        int languageScope = CHANGED_FILES;
        boolean reload = false;
        if (!fullBuild) {
            List<IResourceDelta> modelChanges = collectModelChanges(delta, utilities, progress.split(1));
            for (IResourceDelta change : modelChanges) {
                IFile file = (IFile) change.getResource();
                int scope = buildScope(file.getFileExtension(), change.getKind() != IResourceDelta.CHANGED);
                languageScope = Math.max(languageScope, scope);
                reload |= scope >= VIL_ORDER || change.getKind() != IResourceDelta.CHANGED;
                if (change.getKind() != IResourceDelta.REMOVED) {
                    changedFiles.add(file);
                }
            }
        }

        ModelReloader reloader = Activator.getModelReloader();
        if (reload && reloader != null) {
            progress.subTask("Reloading EASy models");
            progress.checkCanceled();
            if (languageScope == VTL_ORDER) {
                reloader.reloadTemplates(getProject());
            } else {
                reloader.reload(getProject());
            }
        }
        progress.worked(1);

        List<IFile> files = fullBuild || languageScope != CHANGED_FILES
            ? collectProjectFiles(fullBuild ? Integer.MAX_VALUE : languageScope, utilities, progress) : changedFiles;
        files.sort(Comparator.comparingInt(file -> languageOrder(file.getFileExtension())));
        SubMonitor validation = progress.split(1).setWorkRemaining(files.size());
        for (IFile file : files) {
            validation.subTask("Validating " + file.getProjectRelativePath());
            updateMarkers(file, utilities.get(file.getFileExtension()), validation.split(1));
        }
    }

    private List<IResourceDelta> collectModelChanges(IResourceDelta delta, Map<String, ModelUtility<?, ?>> utilities,
        SubMonitor progress) throws CoreException {
        List<IResourceDelta> changes = new ArrayList<>();
        delta.accept(change -> {
            progress.checkCanceled();
            if (change.getResource() instanceof IFile) {
                IFile file = (IFile) change.getResource();
                if ((change.getKind() != IResourceDelta.CHANGED || (change.getFlags() & CONTENT_CHANGES) != 0)
                    && isModelFile(file, utilities)) {
                    changes.add(change);
                }
                return false;
            }
            return true;
        });
        return changes;
    }

    private List<IFile> collectProjectFiles(int scope, Map<String, ModelUtility<?, ?>> utilities, SubMonitor progress)
        throws CoreException {
        List<IFile> files = new ArrayList<>();
        getProject().accept(resource -> {
            progress.checkCanceled();
            if (resource instanceof IFile) {
                IFile file = (IFile) resource;
                if (isModelFile(file, utilities) && languageOrder(file.getFileExtension()) <= scope) {
                    files.add(file);
                }
                return false;
            }
            return true;
        });
        return files;
    }

    private boolean isModelFile(IFile file, Map<String, ModelUtility<?, ?>> utilities) {
        if (!utilities.containsKey(file.getFileExtension()) || file.getLocation() == null) {
            return false;
        }
        URI relativeUri = URI.createFileURI(file.getProjectRelativePath().toPortableString());
        URI location = URI.createFileURI(file.getLocation().toOSString());
        return !excludeBinTarget(relativeUri) && isInPath(location);
    }

    private static int buildScope(String extension, boolean structuralChange) {
        int order = languageOrder(extension);
        // Adding or removing a template can affect imports in other templates.
        return order >= VIL_ORDER || (structuralChange && order == VTL_ORDER) ? order : CHANGED_FILES;
    }

    private static int languageOrder(String extension) {
        if ("ivml".equals(extension)) {
            return IVML_ORDER;
        }
        if ("vil".equals(extension) || "rtvil".equals(extension)) {
            return VIL_ORDER;
        }
        return "vtl".equals(extension) ? VTL_ORDER : Integer.MAX_VALUE;
    }

    private void updateMarkers(IFile file, ModelUtility<?, ?> utility, SubMonitor progress) {
        URI uri = URI.createFileURI(file.getLocation().toOSString());
        try {
            Resource resource;
            if (ValidationUtils.getValidationMode() == ValidationMode.EASY_BUILDER) {
                TranslationResult<?> result = utility.parse(uri);
                progress.checkCanceled();
                // Remove generic markers from earlier EASy builds. Xtext replaces its own validation types.
                file.deleteMarkers(MarkerTypes.NORMAL_VALIDATION, false, IResource.DEPTH_ZERO);
                MessageUtils.processMessages(file, result.getReceiver(), VALIDATION_MARKER);
                resource = utility.getResourceSet(true).getResource(uri, false);
            } else {
                resource = utility.getResourceSet(true).getResource(uri, true);
                IResourceServiceProvider provider = IResourceServiceProvider.Registry.INSTANCE
                    .getResourceServiceProvider(URI.createPlatformResourceURI(file.getFullPath().toString(), true));
                IResourceUIValidatorExtension validator = provider == null ? null
                    : provider.get(IResourceUIValidatorExtension.class);
                if (validator != null) {
                    validator.updateValidationMarkers(file, resource, CheckMode.NORMAL_ONLY, progress);
                }
            }
            if (resource != null) {
                utility.getInjector().getInstance(TaskMarkerContributor.class).updateMarkers(file, resource, progress);
            }
        } catch (CoreException | IOException e) {
            LOG.exception(e);
        }
    }
}
