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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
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

    public static final boolean ENABLED = true; // disable for now, takes long, produces unneeded issues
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
        LOG.info("EASy-Builder " + key + "=" + enabled);
        return enabled;
    }

    @Override
    protected IProject[] build(int kind, Map<String, String> args, IProgressMonitor monitor) throws CoreException {
        boolean execute = true;
        if (kind == FULL_BUILD) {
            execute = isEnabled(args, "easy.builder.full", ENABLED); 
        } else if (kind == INCREMENTAL_BUILD || kind == AUTO_BUILD) {
            execute = isEnabled(args, "easy.builder.incremental", ENABLED);
        }
        if (execute) {
            updateMarkers(kind == FULL_BUILD ? null : getDelta(getProject()), monitor);
        }
        return null;
    }

    @Override
    protected void clean(IProgressMonitor monitor) throws CoreException {
        SubMonitor progress = SubMonitor.convert(monitor);
        Predicate<IFile> modelFiles = getModelFileFilter(getUtilities(), Activator.getModelReloader());
        for (IFile file : collectProjectFiles(Integer.MAX_VALUE, modelFiles, progress)) {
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
        ModelReloader reloader = Activator.getModelReloader();
        Predicate<IFile> modelFiles = getModelFileFilter(utilities, reloader);

        List<IFile> changedFiles = new ArrayList<>();
        boolean fullBuild = delta == null || (delta.getFlags() & IResourceDelta.OPEN) != 0;
        int languageScope = CHANGED_FILES;
        boolean reload = fullBuild;
        if (!fullBuild) {
            List<IResourceDelta> modelChanges = collectModelChanges(delta, modelFiles, progress.split(1));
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

        if (!reload && changedFiles.isEmpty()) {
            return;
        }
        boolean easy = ValidationUtils.getValidationMode() == ValidationMode.EASY_BUILDER;
        int scope = fullBuild ? Integer.MAX_VALUE : languageScope;
        Set<IFile> failed = easy && scope < IVML_ORDER ? failedModels(modelFiles) : new HashSet<>();
        boolean ivmlErrors = failed.stream().anyMatch(file -> "ivml".equals(file.getFileExtension()));
        BuildDependencies graph = new BuildDependencies();
        List<IFile> files;
        if (easy && !ivmlErrors) {
            files = collectProjectFiles(Math.max(scope, VIL_ORDER), modelFiles, progress);
            graph.scan(files, utilities, progress);
            if (scope < VIL_ORDER) {
                if (scope == VTL_ORDER) {
                    changedFiles = files.stream().filter(f -> "vtl".equals(f.getFileExtension())).toList();
                }
                Set<IFile> affected = graph.affected(changedFiles);
                files.removeIf(file -> !affected.contains(file));
                reload |= files.size() > changedFiles.size();
                scope = files.stream().anyMatch(f -> !"vtl".equals(f.getFileExtension())) ? VIL_ORDER : VTL_ORDER;
            }
        } else {
            files = scope == CHANGED_FILES ? changedFiles : collectProjectFiles(scope, modelFiles, progress);
        }
        if (reload && reloader != null) {
            progress.subTask("Reloading EASy models");
            progress.checkCanceled();
            if (scope == VTL_ORDER) {
                reloader.reloadTemplates(getProject());
            } else {
                reloader.reload(getProject());
            }
        }
        progress.worked(1);
        files.sort(Comparator.comparingInt((IFile file) -> languageOrder(file.getFileExtension())).reversed());
        // Old errors on files being rebuilt must not block recovery of their clients.
        failed.removeAll(files);
        validateFiles(graph, files, utilities, failed, progress.split(1));
    }

    private void validateFiles(BuildDependencies graph, List<IFile> files, Map<String, ModelUtility<?, ?>> utilities,
        Set<IFile> failed, SubMonitor validation) throws CoreException {
        validation.setWorkRemaining(files.size());
        boolean ivmlErrors = failed.stream().anyMatch(file -> "ivml".equals(file.getFileExtension()));
        Set<IFile> blocked = graph.affected(failed);
        for (IFile file : graph.ordered(files)) {
            String extension = file.getFileExtension();
            SubMonitor fileProgress = validation.split(1);
            if (blocked.contains(file) || (ivmlErrors && !"ivml".equals(extension))) {
                clearSemanticMarkers(file);
            } else {
                validation.subTask("Validating " + file.getProjectRelativePath());
                if (updateMarkers(file, utilities.get(extension), fileProgress)) {
                    ivmlErrors |= "ivml".equals(extension);
                    blocked.addAll(graph.affected(List.of(file)));
                }
            }
        }
    }

    private Set<IFile> failedModels(Predicate<IFile> modelFiles) throws CoreException {
        Set<IFile> failed = new HashSet<>();
        for (IMarker marker : getProject().findMarkers(VALIDATION_MARKER, false, IResource.DEPTH_INFINITE)) {
            if (marker.getAttribute(IMarker.SEVERITY, -1) == IMarker.SEVERITY_ERROR
                && marker.getResource() instanceof IFile file && modelFiles.test(file)) {
                failed.add(file);
            }
        }
        return failed;
    }

    private List<IResourceDelta> collectModelChanges(IResourceDelta delta, Predicate<IFile> modelFiles,
        SubMonitor progress) throws CoreException {
        List<IResourceDelta> changes = new ArrayList<>();
        delta.accept(change -> {
            progress.checkCanceled();
            if (change.getResource() instanceof IFile) {
                IFile file = (IFile) change.getResource();
                if ((change.getKind() != IResourceDelta.CHANGED || (change.getFlags() & CONTENT_CHANGES) != 0)
                    && modelFiles.test(file)) {
                    changes.add(change);
                }
                return false;
            }
            return true;
        });
        return changes;
    }

    private List<IFile> collectProjectFiles(int scope, Predicate<IFile> modelFiles, SubMonitor progress)
        throws CoreException {
        List<IFile> files = new ArrayList<>();
        getProject().accept(resource -> {
            progress.checkCanceled();
            if (resource instanceof IFile) {
                IFile file = (IFile) resource;
                if (languageOrder(file.getFileExtension()) <= scope && modelFiles.test(file)) {
                    files.add(file);
                }
                return false;
            }
            return true;
        });
        return files;
    }

    private Predicate<IFile> getModelFileFilter(Map<String, ModelUtility<?, ?>> utilities, ModelReloader reloader) {
        Predicate<IFile> configuredPaths = reloader == null ? null : reloader.getModelFileFilter(getProject());
        return file -> utilities.containsKey(file.getFileExtension()) && file.getLocation() != null
            && !excludeBinTarget(URI.createFileURI(file.getProjectRelativePath().toPortableString()))
            && (configuredPaths == null ? isInPath(URI.createFileURI(file.getLocation().toOSString()))
                : configuredPaths.test(file));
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

    private void clearSemanticMarkers(IFile file) throws CoreException {
        // Remove generic markers from earlier EASy builds as well.
        file.deleteMarkers(MarkerTypes.NORMAL_VALIDATION, false, IResource.DEPTH_ZERO);
        file.deleteMarkers(VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
    }

    private boolean updateMarkers(IFile file, ModelUtility<?, ?> utility, SubMonitor progress) {
        URI uri = URI.createFileURI(file.getLocation().toOSString());
        boolean hasErrors = false;
        try {
            Resource resource;
            if (ValidationUtils.getValidationMode() == ValidationMode.EASY_BUILDER) {
                TranslationResult<?> result = utility.parse(uri);
                progress.checkCanceled();
                // Remove generic markers from earlier EASy builds. Xtext replaces its own validation types.
                file.deleteMarkers(MarkerTypes.NORMAL_VALIDATION, false, IResource.DEPTH_ZERO);
                hasErrors = MessageUtils.processMessages(file, result.getReceiver(), VALIDATION_MARKER, uri);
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
        return hasErrors;
    }
}
