package net.ssehub.easy.dslCore.ui;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.core.resources.ICommand;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IWorkspaceDescription;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;
import org.eclipse.xtext.ui.MarkerTypes;
import org.junit.Assert;
import org.junit.Test;

import de.uni_hildesheim.sse.BuildLangModelUtility;
import de.uni_hildesheim.sse.ModelUtility;
import de.uni_hildesheim.sse.vil.templatelang.TemplateLangModelUtility;
import net.ssehub.easy.dslCore.ui.Activator.ModelReloader;
import net.ssehub.easy.dslCore.validation.ValidationUtils;
import net.ssehub.easy.producer.eclipse.persistency.eclipse.EASyNature;

/** Tests validation markers through the registered Eclipse builder. */
public class BuilderTest {
    
    // checkstyle: stop exception type check
    // checkstyle: stop method length check

    /**
     * Checks semantic diagnostics, marker replacement, and the scope of incremental builds.
     *
     * @throws Exception if the test project cannot be built
     */
    @Test
    public void testValidationMarkersAndBuildScope() throws Exception {
        Platform.getBundle("net.ssehub.easy.producer.ui").start();
        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        IWorkspaceDescription settings = workspace.getDescription();
        boolean autoBuilding = settings.isAutoBuilding();
        settings.setAutoBuilding(false);
        workspace.setDescription(settings);
        ModelReloader originalReloader = Activator.getModelReloader();
        AtomicInteger reloads = new AtomicInteger();
        AtomicInteger templateReloads = new AtomicInteger();
        Activator.setModelReloader(new ModelReloader() {
            @Override
            public void reload(IProject project) {
                reloads.incrementAndGet();
            }

            @Override
            public void reloadTemplates(IProject project) {
                templateReloads.incrementAndGet();
            }
        });

        IProject project = workspace.getRoot().getProject("BuilderValidationTest");
        File location = null;
        try {
            project.create(null);
            project.open(null);
            location = project.getLocation().toFile();
            ValidationUtils.addPath(location);
            IProjectDescription description = project.getDescription();
            description.setNatureIds(new String[] {EASyNature.NATURE_ID});
            ICommand command = description.newCommand();
            command.setBuilderName(Builder.BUILDER_ID);
            description.setBuildSpec(new ICommand[] {command});
            project.setDescription(description, null);

            IFile ivml = project.getFile("Example." + ModelUtility.INSTANCE.getExtension());
            IFile otherIvml = project.getFile("Other.ivml");
            IFile vil = project.getFile("Example." + BuildLangModelUtility.INSTANCE.getExtension());
            IFile vtl = project.getFile("Example." + TemplateLangModelUtility.INSTANCE.getExtension());
            write(ivml, "project Example {\n    Integer value = \"invalid\";\n}");
            write(otherIvml, "project Other {}");
            write(vil, "vilScript Example () { main() = : {} }");
            write(vtl, "template Example() { def main() { 'initial' } }");
            project.build(IncrementalProjectBuilder.FULL_BUILD, null);

            IMarker[] markers = ivml.findMarkers(MarkerTypes.NORMAL_VALIDATION, false, IResource.DEPTH_ZERO);
            Assert.assertEquals(1, markers.length);
            Assert.assertTrue(markers[0].isSubtypeOf(IMarker.PROBLEM));
            Assert.assertEquals(IMarker.SEVERITY_ERROR, markers[0].getAttribute(IMarker.SEVERITY, -1));
            Assert.assertEquals(2, markers[0].getAttribute(IMarker.LINE_NUMBER, -1));
            IMarker unrelated = ivml.createMarker(IMarker.PROBLEM);
            IMarker otherIvmlMarker = otherIvml.createMarker(MarkerTypes.NORMAL_VALIDATION);
            IMarker vilMarker = vil.createMarker(MarkerTypes.NORMAL_VALIDATION);
            IMarker vtlMarker = vtl.createMarker(MarkerTypes.NORMAL_VALIDATION);

            write(vtl, "template Example() { def main() { 'updated' } }");
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            Assert.assertEquals(0, reloads.get());
            Assert.assertEquals(0, templateReloads.get());
            Assert.assertTrue(markers[0].exists());
            Assert.assertTrue(otherIvmlMarker.exists());
            Assert.assertTrue(vilMarker.exists());
            Assert.assertFalse(vtlMarker.exists());

            IFile addedTemplate = project.getFile("Added.vtl");
            write(addedTemplate, "template Added() { def main() { 'added' } }");
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            Assert.assertEquals(0, reloads.get());
            Assert.assertEquals(1, templateReloads.get());
            Assert.assertTrue(markers[0].exists());
            Assert.assertTrue(vilMarker.exists());

            addedTemplate.delete(true, null);
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            Assert.assertEquals(0, reloads.get());
            Assert.assertEquals(2, templateReloads.get());
            Assert.assertTrue(markers[0].exists());

            vtlMarker = vtl.createMarker(MarkerTypes.NORMAL_VALIDATION);
            write(ivml, "project Example {\n    Integer value = 1;\n}");
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            Assert.assertEquals(1, reloads.get());
            Assert.assertEquals(0, ivml.findMarkers(MarkerTypes.NORMAL_VALIDATION, false, IResource.DEPTH_ZERO).length);
            Assert.assertFalse(otherIvmlMarker.exists());
            Assert.assertFalse(vilMarker.exists());
            Assert.assertFalse(vtlMarker.exists());
            Assert.assertTrue(unrelated.exists());
        } finally {
            Activator.setModelReloader(originalReloader);
            if (location != null) {
                ValidationUtils.removePath(location);
                project.delete(true, true, null);
            }
            settings.setAutoBuilding(autoBuilding);
            workspace.setDescription(settings);
        }
    }
    
    // checkstyle: resume method length check
    // checkstyle: stop exception type check

    private static void write(IFile file, String text) throws CoreException {
        ByteArrayInputStream input = new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
        if (file.exists()) {
            file.setContents(input, IResource.FORCE, null);
        } else {
            file.create(input, IResource.FORCE, null);
        }
    }
}
