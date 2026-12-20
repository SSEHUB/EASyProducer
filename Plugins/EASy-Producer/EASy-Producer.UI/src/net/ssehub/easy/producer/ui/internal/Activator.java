package net.ssehub.easy.producer.ui.internal;

import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.swt.graphics.Image;
import org.eclipse.ui.plugin.AbstractUIPlugin;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;

import net.ssehub.easy.basics.logger.EASyLoggerFactory;
import net.ssehub.easy.basics.logger.EASyLoggerFactory.EASyLogger;
import net.ssehub.easy.basics.modelManagement.ModelManagementException;
import net.ssehub.easy.basics.progress.ProgressObserver;
import net.ssehub.easy.dslCore.TopLevelModelAccessor;
import net.ssehub.easy.dslCore.ui.ConfigurationEditorFactory;
import net.ssehub.easy.dslCore.ui.Activator.ModelReloader;
import net.ssehub.easy.instantiation.core.model.templateModel.TemplateModel;
import net.ssehub.easy.instantiation.core.model.vilTypes.TypeRegistry;
import net.ssehub.easy.instantiation.java.Registration;
import net.ssehub.easy.producer.core.mgmt.VilArgumentProvider;
import net.ssehub.easy.producer.core.persistence.Configuration;
import net.ssehub.easy.producer.core.persistence.Configuration.PathKind;
import net.ssehub.easy.producer.core.persistence.PersistenceUtils;
import net.ssehub.easy.producer.ui.productline_editor.ConfigurationTableEditorFactory;
import net.ssehub.easy.producer.ui.productline_editor.commands.ReloadModelHandler;
import net.ssehub.easy.producer.ui.project_management.EclipseProjectConfigurationDescriptor;
import net.ssehub.easy.producer.ui.project_management.JavaProjectConfigurationDescriptor;
import net.ssehub.easy.producer.ui.project_management.ProjectConfigurationRegistry;

/**
 * The activator class controls the plug-in life cycle.
 */
public class Activator extends AbstractUIPlugin {

    /**
     * The plug-in ID.
     */
    public static final String PLUGIN_ID = "net.ssehub.easy.producer.ui"; //$NON-NLS-1$

    public static final String PRE = "icons/";
    public static final String ERROR = PRE + "error.png";
    public static final String WARNING = PRE + "warning.png";
    public static final String LOGO = PRE + "logo_icon.png";
    
    /**
     * The shared instance.
     */
    private static Activator plugin;
    private static final ModelReloader MODEL_RELOADER = new ModelReloader() {
        @Override
        public void reload(IProject project) {
            reloadModels(project, false);
        }

        @Override
        public void reloadTemplates(IProject project) {
            reloadModels(project, true);
        }

        @Override
        public Predicate<IFile> getModelFileFilter(IProject project) {
            Configuration config = net.ssehub.easy.producer.eclipse.persistency.eclipse.PersistenceUtils
                .getConfiguration(project);
            Map<PathKind, List<Path>> roots = new EnumMap<>(PathKind.class);
            for (PathKind kind : PathKind.values()) {
                List<Path> paths = new ArrayList<>();
                for (int p = 0; p < config.getPathCount(kind); p++) {
                    paths.add(config.getPathFile(kind, p).toPath().toAbsolutePath().normalize());
                }
                roots.put(kind, paths);
            }
            return file -> {
                PathKind kind = switch (file.getFileExtension()) {
                case "ivml" -> PathKind.IVML;
                case "vil", "rtvil" -> PathKind.VIL;
                case "vtl" -> PathKind.VTL;
                default -> null;
                };
                Path location = file.getLocation().toFile().toPath().normalize();
                return kind != null && roots.get(kind).stream().anyMatch(location::startsWith);
            };
        }
    };

    private static boolean started;
    private static boolean stopped;
    private static boolean javaRegistrationRequested;

    /**
     * The constructor.
     */
    public Activator() {
    }    
    
    /**
     * The builder can load templates before workbench startup or Java service activation completes.
     * Request the Java types explicitly once the workspace is available, before resolving VTL calls.
     */
    static synchronized void initializeVilTypes() {
        if (!javaRegistrationRequested) {
            Registration.register();
            javaRegistrationRequested = true;
        }
        TypeRegistry.runDeferredRegistrations();
    }

    private static void reloadModels(IProject project, boolean templatesOnly) {
        initializeVilTypes();
        try {
            Configuration cfg 
                = net.ssehub.easy.producer.eclipse.persistency.eclipse.PersistenceUtils.getConfiguration(project);
            if (templatesOnly) {
                PersistenceUtils.processLocations(cfg, PathKind.VTL, TemplateModel.INSTANCE.locations(), false, false,
                    ProgressObserver.NO_OBSERVER);
                PersistenceUtils.processLocations(cfg, PathKind.VTL, TemplateModel.INSTANCE.locations(), true, false,
                    ProgressObserver.NO_OBSERVER);
            } else {
                PersistenceUtils.processLocation(cfg, false, false, ProgressObserver.NO_OBSERVER);
                PersistenceUtils.processLocation(cfg, true, false, ProgressObserver.NO_OBSERVER);
            }
        } catch (ModelManagementException e) {
            EASyLoggerFactory.INSTANCE.getLogger(ReloadModelHandler.class, Activator.PLUGIN_ID).warn(
                "While reloading models: " + e.getMessage());
        }
    }

    /**
     * Returns the model reloader.
     * 
     * @return the model reloader
     */
    public static ModelReloader getModelReloader() {
        return MODEL_RELOADER;
    }

    /**
     * The <code>AbstractUIPlugin</code> implementation of this <code>Plugin</code> method refreshes the plug-in
     * actions.<br/>
     * This instance is created.
     * 
     * @param context the bundle context for this plug-in
     * @exception Exception if this plug-in did not start up properly
     */
    //checkstyle: stop exception type check 
    public void start(BundleContext context) throws Exception {
        super.start(context);
        plugin = this;
        start();
    }

    /**
     * Start code for RCP application.
     */
    public static void start() {
        if (!started) {
            started = true;
            ProjectConfigurationRegistry.registerProjectDescriptor(new JavaProjectConfigurationDescriptor());
            ProjectConfigurationRegistry.registerProjectDescriptor(new EclipseProjectConfigurationDescriptor());
            VilArgumentProvider.add(new VilClasspathProvider("classpath"));
            EASyPreferenceStore.loadOnStart();
            TopLevelModelAccessor.register(IvmlModelAccessor.EXTENSION, IvmlModelAccessor.INSTANCE);
            TopLevelModelAccessor.register(VilModelAccessor.EXTENSION, VilModelAccessor.INSTANCE);
            ConfigurationEditorFactory.setCreator(new ConfigurationTableEditorFactory());
            net.ssehub.easy.dslCore.ui.Activator.setModelReloader(MODEL_RELOADER);
        }
    }

    /**
     * The <code>AbstractUIPlugin</code> implementation of this
     * <code>Plugin</code> method saves this plug-in's preference
     * and dialog stores and shuts down its image registry (if they are in use).
     * 
     * @param context the bundle context for this plug-in
     * @exception Exception if this plug-in did not start up properly
     */
    @Override
    public void stop(BundleContext context) throws Exception {
        plugin = null;
        stop();
        super.stop(context);
    }
    
    /**
     * Stop code for RCP application.
     */
    public static void stop() {
        if (!stopped) {
            stopped = true;
            TopLevelModelAccessor.unregister(IvmlModelAccessor.EXTENSION);
            TopLevelModelAccessor.unregister(VilModelAccessor.EXTENSION);
        }
    }

    /**
     * Returns the shared instance.
     *
     * @return the shared instance
     */
    public static Activator getDefault() {
        return plugin;
    }    
    //checkstyle: resume exception type check 

    /**
     * Returns an image descriptor for the image file at the given plug-in relative path.
     * 
     * @param path the path of the image inside <b>this plug-in</b>.
     * @return the image descriptor
     */
    public static ImageDescriptor getImageDescriptor(String path) {
        return imageDescriptorFromPlugin(PLUGIN_ID, path);
    }
    
    /**
     * Get icon by path.
     * 
     * @param path the path to the image/icon
     * @return the image/icon
     */
    public static Image getImage(String path) {
        URL url = Activator.class.getClassLoader().getResource(path);
        return ImageDescriptor.createFromURL(url).createImage();
    }
    
    /**
     * Returns the EASy logger for the specified class.
     * 
     * @param cls the class to return the logger for
     * @return the logger
     */
    public static EASyLogger getLogger(Class<?> cls) {
        return EASyLoggerFactory.INSTANCE.getLogger(cls, PLUGIN_ID);        
    }
    
    /**
     * Returns the version of the specified bundle as specified in its manifest.
     * 
     * @return The version in the following format: <code>&lt;number&gt;.&lt;number&gt;.&lt;number&gt;</code>
     */
    public static String getVersion() {
        Bundle bundle = Platform.getBundle(PLUGIN_ID);
        return (null != bundle) ? bundle.getVersion().toString() : "<unknown version>"; 
    }

}
