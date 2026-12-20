package net.ssehub.easy.dslCore.ui;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.core.resources.ICommand;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IWorkspaceDescription;
import org.eclipse.core.resources.IncrementalProjectBuilder;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IExtension;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.emf.common.util.URI;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.xtext.ui.MarkerTypes;
import org.eclipse.xtext.ui.editor.quickfix.IssueResolutionProvider;
import org.eclipse.xtext.ui.editor.quickfix.XtextResourceMarkerAnnotationModel;
import org.eclipse.xtext.ui.editor.validation.MarkerCreator;
import org.eclipse.xtext.ui.editor.validation.MarkerIssueProcessor;
import org.eclipse.xtext.ui.util.IssueUtil;
import org.eclipse.xtext.ui.validation.MarkerTypeProvider;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import org.osgi.framework.FrameworkUtil;

import de.uni_hildesheim.sse.BuildLangModelUtility;
import de.uni_hildesheim.sse.ModelUtility;
import de.uni_hildesheim.sse.vil.templatelang.TemplateLangModelUtility;
import net.ssehub.easy.dslCore.ui.Activator.ModelReloader;
import net.ssehub.easy.dslCore.validation.ValidationUtils;
import net.ssehub.easy.producer.eclipse.PLPWorkspaceListener;
import net.ssehub.easy.producer.eclipse.persistency.eclipse.EASyNature;

/** Tests validation markers through the registered Eclipse builder. */
public class BuilderTest {

    private static final String VALID_IVML = """
        project Example {
            const Boolean withPluginsDflt = false;
            Boolean withPlugins = withPluginsDflt;
            freeze { withPluginsDflt; }
        }
        """;
    private static final String INVALID_IVML = VALID_IVML.replace("= false;", "= \"true\";");
    
    // checkstyle: stop exception type check
    // checkstyle: stop method length check

    /**
     * Checks semantic diagnostics, marker replacement, and the scope of incremental builds.
     *
     * @throws Exception if the test project cannot be built
     */
    @Test
    public void testValidationMarkersAndBuildScope() throws Exception {
        Assume.assumeTrue(Builder.ENABLED);
        checkBuilderNatureRegistration();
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
            write(ivml, INVALID_IVML);
            write(otherIvml, "project Other {}");
            write(vil, "vilScript Example () { main() = : {} }");
            write(vtl, "template Example() { def main() { 'initial' } }");
            IMarker legacyMarker = ivml.createMarker(MarkerTypes.NORMAL_VALIDATION);
            project.build(IncrementalProjectBuilder.FULL_BUILD, null);

            Assert.assertFalse(legacyMarker.exists());
            IMarker[] markers = ivml.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
            Assert.assertEquals(1, markers.length);
            Assert.assertEquals(1, reloads.getAndSet(0));
            Assert.assertTrue(markers[0].isSubtypeOf(IMarker.PROBLEM));
            Assert.assertEquals(IMarker.SEVERITY_ERROR, markers[0].getAttribute(IMarker.SEVERITY, -1));
            Assert.assertEquals(2, markers[0].getAttribute(IMarker.LINE_NUMBER, -1));
            checkEditorAnnotation(ivml, markers[0]);
            IMarker unrelated = ivml.createMarker(IMarker.PROBLEM);
            IMarker otherIvmlMarker = otherIvml.createMarker(Builder.VALIDATION_MARKER);
            IMarker vilMarker = vil.createMarker(Builder.VALIDATION_MARKER);
            IMarker vtlMarker = vtl.createMarker(Builder.VALIDATION_MARKER);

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

            vtlMarker = vtl.createMarker(Builder.VALIDATION_MARKER);
            write(ivml, VALID_IVML);
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            Assert.assertEquals(1, reloads.get());
            Assert.assertEquals(0, ivml.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO).length);
            Assert.assertFalse(otherIvmlMarker.exists());
            Assert.assertFalse(vilMarker.exists());
            Assert.assertFalse(vtlMarker.exists());
            Assert.assertTrue(unrelated.exists());

            String invalidVil = """
                vilScript Example () {
                    main() = : {
                        Integer value = "text";
                    }
                }
                """;
            write(vil, invalidVil);
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            int variable = invalidVil.indexOf("value");
            checkMarkerLocation(vil, 3, variable, variable + "value".length());

            String invalidSyntax = """
                project Example {
                    Boolean a = false;

                    Boolean b = );
                }
                """;
            write(ivml, invalidSyntax);
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            int declaration = invalidSyntax.lastIndexOf("Boolean");
            checkMarkerLocation(ivml, 4, declaration, declaration + "Boolean".length());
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

    /**
     * Checks that Eclipse can associate the nature-owned builder with an unambiguous nature.
     *
     * @throws CoreException if Eclipse cannot instantiate the builder extension
     */
    private static void checkBuilderNatureRegistration() throws CoreException {
        IExtension[] extensions = Platform.getExtensionRegistry()
            .getExtensionPoint(ResourcesPlugin.PI_RESOURCES, ResourcesPlugin.PT_NATURES).getExtensions();
        int registrations = 0;
        int builderOwners = 0;
        for (IExtension extension : extensions) {
            if (EASyNature.NATURE_ID.equals(extension.getUniqueIdentifier())) {
                registrations++;
                for (var element : extension.getConfigurationElements()) {
                    if ("builder".equals(element.getName()) && Builder.BUILDER_ID.equals(element.getAttribute("id"))) {
                        builderOwners++;
                    }
                }
            }
        }
        Assert.assertEquals("EASy nature registrations", 1, registrations);
        Assert.assertEquals("EASy nature declarations owning the builder", 1, builderOwners);

        IExtension declaration = Platform.getExtensionRegistry()
            .getExtension(ResourcesPlugin.PI_RESOURCES, ResourcesPlugin.PT_BUILDERS, Builder.BUILDER_ID);
        Assert.assertNotNull(declaration);
        Object builder = declaration.getConfigurationElements()[0].createExecutableExtension("run");
        Assert.assertSame("Loading the builder must activate the bundle that supplies model paths",
            Platform.getBundle("net.ssehub.easy.producer.ui"), FrameworkUtil.getBundle(builder.getClass()));
    }
    
    /**
     * Builds a configured model before the project has been loaded into the model registry.
     *
     * @throws Exception if the test project cannot be built
     */
    @Test
    public void testBuildUsesConfiguredPathsBeforeModelRegistration() throws Exception {
        Assume.assumeTrue(Builder.ENABLED);
        IWorkspace workspace = ResourcesPlugin.getWorkspace();
        IWorkspaceDescription settings = workspace.getDescription();
        boolean autoBuilding = settings.isAutoBuilding();
        settings.setAutoBuilding(false);
        workspace.setDescription(settings);
        IProject project = workspace.getRoot().getProject("ConfiguredBuilderValidationTest");
        PLPWorkspaceListener.disableFor(project);
        try {
            project.create(null);
            project.open(null);
            IProjectDescription description = project.getDescription();
            description.setNatureIds(new String[] {EASyNature.NATURE_ID});
            ICommand command = description.newCommand();
            command.setBuilderName(Builder.BUILDER_ID);
            description.setBuildSpec(new ICommand[] {command});
            project.setDescription(description, null);

            IFolder models = project.getFolder("src/main/easy");
            project.getFolder("src").create(false, true, null);
            project.getFolder("src/main").create(false, true, null);
            models.create(false, true, null);
            IFile ivml = models.getFile("Example." + ModelUtility.INSTANCE.getExtension());
            IFile importer = models.getFile("AImporter.ivml");
            IFile dependency = models.getFile("ZDependency.ivml");
            IFile warning = models.getFile("WarnDiscouragedName.ivml");
            IFile vtl = models.getFile("BadTemplate.vtl");
            IFile javaExpression = models.getFile("JavaExpression.vtl");
            IFile outsideModelPath = project.getFile("Outside.ivml");
            write(project.getFile(".EASyProducer"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <configuration>
                    <path kind="IVML" value="src/main/easy/" />
                    <path kind="VIL" value="src/main/easy/" />
                    <path kind="VTL" value="src/main/easy/" />
                </configuration>
                """);
            write(ivml, INVALID_IVML);
            write(importer, "project AImporter { import ZDependency; Boolean value = flag; }");
            write(dependency, "project ZDependency { Boolean flag = true; }");
            String discouragedName = """
                project WarnDiscouragedName {
                    Boolean
                        Version = false;
                }
                """;
            write(warning, discouragedName);
            write(vtl, "template BadTemplate() { def main() { new NoSuchArtifact(); } }");
            write(javaExpression, """
                @advice(Example)
                template JavaExpression() {
                    def calls(JavaCodeBlockInterface block, JavaCodeClass cls) {
                        block.addCall("service.configure").addArgument("c");
                        cls.addToString().addReturn("value");
                    }
                    def JavaCodeExpression example() { new JavaCodeExpression(); }
                }
                """);
            write(outsideModelPath, "project Outside { Boolean a = \"false\"; }");
            Assert.assertFalse(ValidationUtils.isInPath(URI.createFileURI(ivml.getLocation().toOSString())));

            project.build(IncrementalProjectBuilder.FULL_BUILD, null);
            Assert.assertEquals(0, importer.findMarkers(Builder.VALIDATION_MARKER, false,
                IResource.DEPTH_ZERO).length);
            IMarker[] warningMarkers = warning.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
            Assert.assertEquals(1, warningMarkers.length);
            Assert.assertEquals(IMarker.SEVERITY_WARNING, warningMarkers[0].getAttribute(IMarker.SEVERITY, -1));
            int name = discouragedName.indexOf("Version");
            checkMarkerLocation(warning, 3, name, name + "Version".length());
            Assert.assertEquals(0, vtl.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO).length);
            IMarker[] markers = ivml.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
            Assert.assertEquals(1, markers.length);
            checkEditorAnnotation(ivml, markers[0]);
            Assert.assertEquals(0, outsideModelPath.findMarkers(Builder.VALIDATION_MARKER, false,
                IResource.DEPTH_ZERO).length);

            write(ivml, VALID_IVML);
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            Assert.assertFalse(markers[0].exists());
            Assert.assertTrue(vtl.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO).length > 0);
            Assert.assertEquals(0, javaExpression.findMarkers(Builder.VALIDATION_MARKER, false,
                IResource.DEPTH_ZERO).length);

            write(ivml, INVALID_IVML);
            project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
            markers = ivml.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
            Assert.assertEquals(1, markers.length);
            checkEditorAnnotation(ivml, markers[0]);
            Assert.assertEquals(0, vtl.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO).length);
            checkDependencyRecovery(project, models, ivml, vtl);
            Assert.assertEquals(0, markers(javaExpression).length);
        } finally {
            if (project.exists()) {
                net.ssehub.easy.producer.eclipse.persistency.eclipse.PersistenceUtils.closeProject(project);
                project.delete(true, true, null);
            }
            PLPWorkspaceListener.reenableFor(project);
            settings.setAutoBuilding(autoBuilding);
            workspace.setDescription(settings);
        }
    }

    // checkstyle: resume method length check
    // checkstyle: resume exception type check

    /**
     * Checks that one broken shared template blocks only its clients until it is repaired.
     *
     * @param project the configured project
     * @param models the configured model folder
     * @param ivml the currently invalid variability model
     * @param unrelated a template with an independent error
     * @throws CoreException if workspace operations fail
     */
    private static void checkDependencyRecovery(IProject project, IFolder models, IFile ivml, IFile unrelated)
        throws CoreException {
        IFile shared = models.getFile("ZShared.vtl");
        IFile middle = models.getFile("Middle.vtl");
        IFile client = models.getFile("AClient.vtl");
        IFile script = models.getFile("Client.vil");
        String broken = "template ZShared() { def shared() { 'value: $undefinedProbe ' missingOperation(); } }";
        write(shared, broken);
        write(middle, "import ZShared; template Middle(Configuration config, FileArtifact target) { "
            + "def middle() { shared(); } }");
        write(client, "import Middle; template AClient() { def main() { middle(); localError(); } }");
        write(script, "import Middle; vilScript Client() { main() = : { scriptError(); } }");
        write(ivml, VALID_IVML);
        project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
        checkSharedDiagnostics(shared);
        checkSingleError(unrelated, "NoSuchArtifact");
        Assert.assertEquals(0, markers(middle).length);
        Assert.assertEquals(0, markers(client).length);
        Assert.assertEquals(0, markers(script).length);

        // Editing only a client must respect errors on dependencies outside this delta.
        write(client, "import Middle; template AClient() { def main() { middle(); otherError(); } }");
        project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
        Assert.assertEquals(0, markers(client).length);
        checkSharedDiagnostics(shared);

        write(shared, "template ZShared() { def shared() { 'ok' } }");
        project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
        Assert.assertEquals(0, markers(shared).length);
        Assert.assertEquals(0, markers(middle).length);
        checkSingleError(client, "otherError");
        checkSingleError(script, "scriptError");

        write(shared, "template ZShared() { def shared() { missingOperation(); } }");
        project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, null);
        checkSingleError(shared, "missingOperation");
        Assert.assertEquals(0, markers(client).length);
        Assert.assertEquals(0, markers(script).length);
        checkSingleError(unrelated, "NoSuchArtifact");
    }

    private static void checkSharedDiagnostics(IFile file) throws CoreException {
        IMarker[] issues = markers(file);
        Assert.assertEquals(2, issues.length);
        boolean warning = false;
        boolean error = false;
        for (IMarker issue : issues) {
            String message = issue.getAttribute(IMarker.MESSAGE, "");
            if (message.contains("undefinedProbe")) {
                warning = true;
                Assert.assertEquals(message, IMarker.SEVERITY_WARNING, issue.getAttribute(IMarker.SEVERITY, -1));
            } else {
                error = true;
                Assert.assertTrue(message, message.contains("missingOperation"));
                Assert.assertEquals(message, IMarker.SEVERITY_ERROR, issue.getAttribute(IMarker.SEVERITY, -1));
            }
        }
        Assert.assertTrue(warning && error);
    }

    private static IMarker[] markers(IFile file) throws CoreException {
        return file.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
    }

    private static void checkSingleError(IFile file, String text) throws CoreException {
        IMarker[] errors = markers(file);
        Assert.assertEquals(file.getName() + java.util.Arrays.stream(errors)
            .map(marker -> marker.getAttribute(IMarker.MESSAGE, "")).toList(), 1, errors.length);
        Assert.assertEquals(IMarker.SEVERITY_ERROR, errors[0].getAttribute(IMarker.SEVERITY, -1));
        String message = errors[0].getAttribute(IMarker.MESSAGE, "");
        Assert.assertTrue(message, message.contains(text));
    }

    /**
     * Checks that a marker covers the expected characters on the given line.
     *
     * @param file the file with the marker
     * @param line the expected line
     * @param start the expected start of the marker range
     * @param end the expected end of the marker range
     * @throws CoreException if the markers cannot be read
     */
    private static void checkMarkerLocation(IFile file, int line, int start, int end) throws CoreException {
        IMarker[] markers = file.findMarkers(Builder.VALIDATION_MARKER, false, IResource.DEPTH_ZERO);
        StringBuilder locations = new StringBuilder();
        for (IMarker marker : markers) {
            int actualLine = marker.getAttribute(IMarker.LINE_NUMBER, -1);
            int actualStart = marker.getAttribute(IMarker.CHAR_START, -1);
            int actualEnd = marker.getAttribute(IMarker.CHAR_END, -1);
            if (line == actualLine && start == actualStart && end == actualEnd) {
                return;
            }
            locations.append(marker.getAttribute(IMarker.MESSAGE)).append(" at line ").append(actualLine)
                .append(", character range ").append(actualStart).append('-').append(actualEnd).append('\n');
        }
        Assert.fail("No marker at line " + line + ", character range " + start + "-" + end + " in " + file
            + "\nActual markers:\n" + locations);
    }

    /**
     * Checks that Xtext can show the diagnostic and preserves it when refreshing its validation markers.
     * 
     * @param file the expected file
     * @param marker the expected marker
     */
    private static void checkEditorAnnotation(IFile file, IMarker marker) throws CoreException {
        Document document = new Document(INVALID_IVML);
        XtextResourceMarkerAnnotationModel model = new XtextResourceMarkerAnnotationModel(file,
            new IssueResolutionProvider.NullImpl(), new IssueUtil());
        model.connect(document);
        try {
            Annotation annotation = model.getAnnotationIterator().next();
            Assert.assertEquals(marker.getAttribute(IMarker.MESSAGE), annotation.getText());
            Assert.assertEquals("org.eclipse.xtext.ui.editor.error", annotation.getType());
            Position position = model.getPosition(annotation);
            Assert.assertEquals(marker.getAttribute(IMarker.CHAR_START, -1), position.getOffset());
            Assert.assertTrue(position.getLength() > 0);

            MarkerIssueProcessor processor = new MarkerIssueProcessor(file, model, new MarkerCreator(),
                new MarkerTypeProvider());
            processor.processIssues(List.of(), new NullProgressMonitor());
            Assert.assertTrue("The editor's validation erased the builder's diagnostic", marker.exists());
        } finally {
            model.disconnect(document);
        }
    }

    private static void write(IFile file, String text) throws CoreException {
        ByteArrayInputStream input = new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
        if (file.exists()) {
            file.setContents(input, IResource.FORCE, null);
        } else {
            file.create(input, IResource.FORCE, null);
        }
    }
}
