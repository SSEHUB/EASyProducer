package net.ssehub.easy.dslCore.ui;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.swt.graphics.Point;
import org.eclipse.xtext.parser.IParser;
import org.eclipse.xtext.resource.IResourceFactory;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.IImageHelper;
import org.eclipse.xtext.ui.editor.contentassist.AbstractContentProposalProvider;
import org.eclipse.xtext.ui.editor.contentassist.ContentAssistContext;
import org.eclipse.xtext.ui.editor.contentassist.ICompletionProposalAcceptor;
import org.eclipse.xtext.ui.editor.contentassist.IContentProposalProvider;
import org.junit.Assert;
import org.junit.Test;

import com.google.inject.Injector;

import de.uni_hildesheim.sse.ivml.ui.internal.IvmlActivator;
import de.uni_hildesheim.sse.vil.templatelang.ui.internal.TemplatelangActivator;
import de.uni_hildesheim.sse.vil.buildlang.ui.internal.BuildlangActivator;

/** Checks content assist through the Eclipse language injector. */
public class ContentAssistTest {

    /**
     * Checks lexical scope in nested IVML let and conditional expressions.
     *
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testNestedIvmlExpressions() throws IOException, ReflectiveOperationException {
        String text = "project Other { Integer unrelated; } "
            + "project Demo { Integer limit; "
            + "def Integer calculate(Integer step) = let Integer outer = step in "
            + "if true then let Integer inner = outer in (^0 + limit) "
            + "else let Integer sibling = limit in sibling endif; }";
        Document document = new Document(text.replace("^", ""));
        List<String> proposals = getIvmlProposals(document, text.indexOf('^')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        for (String name : List.of("limit", "step", "outer", "inner")) {
            Assert.assertTrue(name + " is missing from " + proposals, hasIvmlName(proposals, name));
        }
        for (String name : List.of("unrelated", "sibling")) {
            Assert.assertFalse(name + " leaked into " + proposals, hasIvmlName(proposals, name));
        }
    }

    /**
     * Checks typed-prefix completion for an unsaved compound member in a nested eval.
     *
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlNestedCompoundScope() throws IOException, ReflectiveOperationException {
        String text = "project Demo { compound Box { Integer threshold; eval { eval { thr^ > 0; } } } }";
        Document document = new Document(text.replace("^", ""));
        ICompletionProposal proposal = getIvmlProposals(document, text.indexOf('^')).stream()
            .filter(p -> p.getDisplayString().startsWith("threshold : ")).findFirst()
            .orElseThrow(() -> new AssertionError("Missing completion for threshold"));
        proposal.apply(document);
        Assert.assertEquals(text.replace("thr^", "threshold"), document.get());
    }

    /**
     * Checks completion after navigating through a compound field.
     *
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlCompoundMemberChain() throws IOException, ReflectiveOperationException {
        String header = "project Demo { compound Base { Integer value; } compound Inner refines Base {} "
            + "compound Box { Inner inner; } Box box; Integer test = box.inner.";
        for (String prefix : List.of("", "val")) {
            String text = header + prefix + "^; }";
            Document document = new Document(text.replace("^", ""));
            ICompletionProposal proposal = getIvmlProposals(document, text.indexOf('^')).stream()
                .filter(p -> p.getDisplayString().startsWith("value : ")).findFirst()
                .orElseThrow(() -> new AssertionError("Missing completion for value with prefix " + prefix));
            proposal.apply(document);
            Assert.assertEquals(header + "value; }", document.get());
        }
    }

    /**
     * Checks that an iterator is visible in a predicate nested in a let expression.
     *
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlContainerPredicate() throws IOException, ReflectiveOperationException {
        String text = "project Demo { setOf(Integer) numbers; Integer bound; "
            + "let Integer outer = bound in numbers->select(Integer item | (it^ < outer)); }";
        Document document = new Document(text.replace("^", ""));
        ICompletionProposal proposal = getIvmlProposals(document, text.indexOf('^')).stream()
            .filter(p -> "item : Integer".equals(p.getDisplayString())).findFirst()
            .orElseThrow(() -> new AssertionError("Missing completion for container iterator"));
        proposal.apply(document);
        Assert.assertEquals(text.replace("it^", "item"), document.get());
    }

    /**
     * Checks that an IVML local's declared type supplies the operation proposals.
     *
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlStringOperation() throws IOException, ReflectiveOperationException {
        String text = "project Demo { let String title = \"abc\" in title.si^; }";
        Document document = new Document(text.replace("^", ""));
        ICompletionProposal proposal = getIvmlProposals(document, text.indexOf('^')).stream()
            .filter(p -> p.getDisplayString().startsWith("size(")).findFirst()
            .orElseThrow(() -> new AssertionError("Missing completion for String.size"));
        proposal.apply(document);
        Assert.assertEquals(text.replace("si^", "size()"), document.get());
    }

    /**
     * Checks enum values in a declaration initializer with an empty prefix.
     *
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlEnumInitializer() throws IOException, ReflectiveOperationException {
        String text = "project Demo { enum Color { blue, red }; Color choice = ^; }";
        Document document = new Document(text.replace("^", ""));
        List<String> proposals = getIvmlProposals(document, text.indexOf('^')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(proposals.toString(), proposals.contains("blue : Color"));
        Assert.assertTrue(proposals.toString(), proposals.contains("red : Color"));
    }

    /**
     * Checks the IVML header and restricted imports, including partial keywords.
     *
     * @throws IOException if a test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlHeader() throws IOException, ReflectiveOperationException {
        checkIvmlCompletion("pro^", "pro^", "project <name> {\n}");
        String base = "project Base { interface Public {} } ";
        checkIvmlCompletion(base + "project P { import Ba^; }", "Ba^", "Base");
        checkIvmlCompletion(base + "project P { insert Base::Pu^; }", "Pu^", "Public");
        checkIvmlCompletion(base + "project P { conflicts Ba^; }", "Ba^", "Base");
        checkIvmlCompletion("project P { ins^ }", "ins^", "insert <Project>;");
        checkIvmlCompletion("project P { imp^ }", "imp^", "import <Project>::<Interface>;");
        checkIvmlCompletion("project P { con^ }", "con^", "conflicts <Project>;");
        checkIvmlCompletion("project P { imp^ }", "imp^", "import <Project> with (version >= v1.0);");
    }

    /**
     * Checks declaration forms and the distinction between project and compound bodies.
     *
     * @throws IOException if a test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlDeclarations() throws IOException, ReflectiveOperationException {
        checkIvmlCompletion("project P { abs^ }", "abs^", "abstract compound <name> { }");
        checkIvmlCompletion("project P { def^ }", "def^", "def static <Type> <name>() = <Expression>;");
        checkIvmlCompletion("project P { ann^ }", "ann^", "annotate <Type> <name> to .;");
        checkIvmlCompletion("project P { compound C { con^ } }", "con^", "const <Type> <name> = <Value>;");
        checkIvmlCompletion("project P { compound C { An^ } }", "An^", "Any <name>;");
        String text = "project P { compound C { ^ } }";
        List<String> labels = getIvmlProposals(new Document(text.replace("^", "")), text.indexOf('^')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        for (String invalid : List.of("freeze ", "def ", "attribute ", "annotate ", "refBy(<RefType>)")) {
            Assert.assertFalse(labels.toString(), labels.stream().anyMatch(label -> label.startsWith(invalid)));
        }
    }

    /**
     * Checks expression proposals and punctuation in partially completed declarations.
     *
     * @throws IOException if a test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlExpressionTemplates() throws IOException, ReflectiveOperationException {
        checkIvmlCompletion("project P { refTo(Integer) ptr = ref^; }", "ref^", "refBy(<Expression>)");
        checkIvmlCompletion("project P { Boolean flag = tr^; }", "tr^", "true");
        checkIvmlCompletion("project P { setOf(In^) items; }", "In^", "Integer");
        checkIvmlCompletion("project P { enum Color { red, blue }; Color c = re^; }", "re^", "Color.red");
        checkIvmlCompletion("project P { enum Color { red, blue }; Color c = Color.bl^; }", "bl^", "blue");
        checkIvmlCompletion("project P { Integer n = if^; }", "if^", "if <Condition> then <Then> else <Else> endif");
    }

    /**
     * Checks nested declaration bodies and inheritance in the current editor document.
     *
     * @throws IOException if a test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlNestedDeclarations() throws IOException, ReflectiveOperationException {
        checkIvmlCompletion("project P { compound Base {} compound Child refines Ba^ {} }", "Ba^", "Base");
        checkIvmlCompletion("project P { assign (a = true) to { seq^ } }", "seq^", "sequenceOf(<Type>) <name>;");
        checkIvmlCompletion("project P { compound Base { Integer x; } compound C refines Base { Integer y; } "
            + "C value = ^; }", "^", "{ y = <Value>, x = <Value> }");
        checkIvmlCompletion("project P { def An^ op() = true; }", "An^", "Any");
        checkIvmlCompletion("project P { freeze { ^; } }", "^", ".");
    }

    /**
     * Checks project sections, expressions and declaration forms after existing elements.
     *
     * @throws IOException if a test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlSections() throws IOException, ReflectiveOperationException {
        checkIvmlCompletion("project P { version v1.0; import Base; con^ }", "con^", "conflicts <Project>;");
        checkIvmlCompletion("project P { interface I { exp^ } }", "exp^", "export <name>;");
        checkIvmlCompletion("project P { Integer a; fre^ }", "fre^", "freeze { .; } but (<name> | <Condition>)");
        checkIvmlCompletion("project P { Integer a; ass^ }", "ass^",
            "assign (<Attribute> = <Value>) to { <Type> <name>; }");
        checkIvmlCompletion("project P { def Integer f(Integer n) = n; Integer result = f^; }", "f^", "f(<n>)");
        checkIvmlCompletion("project P { eval { ev^ } }", "ev^", "eval { <Expression>; }");
        checkIvmlCompletion("project P { Integer a; con^ }", "con^", "const <Type> <name> = <Value>;");
    }

    /**
     * Checks empty lines at the start of a file and before the project closing brace.
     *
     * @throws IOException if a test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIvmlBlankLines() throws IOException, ReflectiveOperationException {
        checkIvmlCompletion("^", "^", "project <name> {\n}");
        String text = "project P {\n    Integer count;\n    freeze { count; }\n    ^\n}";
        List<String> labels = getIvmlProposals(new Document(text.replace("^", "")), text.indexOf('^')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertEquals(labels.toString(), 1, labels.stream().filter("Integer <name>;"::equals).count());
        Assert.assertEquals(labels.toString(), 1, labels.stream().filter("count : Integer"::equals).count());
        Assert.assertFalse(labels.toString(), labels.stream().anyMatch(label -> label.startsWith("import ")));
    }

    /**
     * Applies the actual editor proposal and parses the result with concrete placeholder values.
     *
     * @param text the document with a caret
     * @param prefix the prefix including the caret
     * @param insertion the expected insertion
     * @throws IOException if the test project cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static void checkIvmlCompletion(String text, String prefix, String insertion)
        throws IOException, ReflectiveOperationException {
        Document document = new Document(text.replace("^", ""));
        List<ICompletionProposal> proposals = getIvmlProposals(document, text.indexOf('^'));
        for (ICompletionProposal proposal : proposals) {
            Document copy = new Document(document.get());
            proposal.apply(copy);
            if (text.replace(prefix, insertion).equals(copy.get())) {
                String source = copy.get().replace("<Type>", "Integer").replace("<Value>", "1")
                    .replace("<Condition>", "true").replaceAll("<([A-Za-z]+)>", "$1");
                Injector injector = IvmlActivator.getInstance().getInjector(IvmlActivator.DE_UNI_HILDESHEIM_SSE_IVML);
                Assert.assertFalse(source, injector.getInstance(IParser.class).parse(new StringReader(source))
                    .hasSyntaxErrors());
                return;
            }
        }
        Assert.fail(text + " missing " + insertion + " in "
            + proposals.stream().map(ICompletionProposal::getDisplayString).toList());
    }

    /**
     * Checks for a typed name in the proposals.
     *
     * @param proposals the proposal labels
     * @param name the expected name
     * @return whether the name was proposed
     */
    private static boolean hasIvmlName(List<String> proposals, String name) {
        return proposals.stream().anyMatch(proposal -> proposal.startsWith(name + " : "));
    }

    /**
     * Checks script, rule, block and loop scopes inside a nested VIL statement.
     *
     * @throws IOException if the test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testNestedVilRule() throws IOException, ReflectiveOperationException {
        String text = String.join("\n",
            "vilScript Different(String otherScript) {}",
            "vilScript Demo(String scriptParam) {",
            "    String global;",
            "    main(String ruleParam) = : {",
            "        String outer;",
            "        for (String item : values) {",
            "            String parent;",
            "            if (true) {",
            "                |",
            "                String later;",
            "            } else {",
            "                String sibling;",
            "            }",
            "        }",
            "    }",
            "}");
        Document document = new Document(text.replace("|", ""));
        List<String> proposals = getVilProposals(document, text.indexOf('|')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        for (String name : List.of("scriptParam", "global", "ruleParam", "outer", "item", "parent")) {
            Assert.assertTrue(name + " is missing from " + proposals, proposals.contains(name + " : String"));
        }
        for (String name : List.of("later", "sibling", "otherScript")) {
            Assert.assertFalse(name + " leaked into " + proposals, proposals.contains(name + " : String"));
        }
    }

    /**
     * Checks completion and replacement of a prefix in an incomplete VIL statement.
     *
     * @throws IOException if the test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIncompleteVilStatement() throws IOException, ReflectiveOperationException {
        String text = "vilScript Demo() { main() = : { String localName; if (true) { localN| } } }";
        Document document = new Document(text.replace("|", ""));
        List<ICompletionProposal> proposals = getVilProposals(document, text.indexOf('|'));
        ICompletionProposal proposal = proposals.stream().filter(p -> "localName : String".equals(p.getDisplayString()))
            .findFirst().orElseThrow(() -> new AssertionError("Missing completion for localName"));
        proposal.apply(document);
        Assert.assertEquals(text.replace("localN|", "localName"), document.get());
    }

    /**
     * Checks that an initializer sees the surrounding map iterator and earlier declarations.
     *
     * @throws IOException if the test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilInitializerInMap() throws IOException, ReflectiveOperationException {
        String text = "vilScript Demo() { main() = : { map(String item : values) { String current = it|; }; } }";
        Document document = new Document(text.replace("|", ""));
        List<String> proposals = getVilProposals(document, text.indexOf('|')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(proposals.toString(), proposals.contains("item : String"));
    }

    /**
     * Checks that typed rule arguments include matching variables from a nested block.
     *
     * @throws IOException if the test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilRuleArgument() throws IOException, ReflectiveOperationException {
        String text = "vilScript Demo() { sink(String input) = : {} "
            + "main() = : { if (true) { String nested; Integer nextNumber; sink(ne|); } } }";
        Document document = new Document(text.replace("|", ""));
        List<String> proposals = getVilProposals(document, text.indexOf('|')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(proposals.toString(), proposals.contains("nested : String"));
        Assert.assertFalse(proposals.toString(), proposals.contains("nextNumber : Integer"));
    }

    /**
     * Checks that completion resolves the type of a nested local receiver.
     *
     * @throws IOException if the test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilOperationOnNestedVariable() throws IOException, ReflectiveOperationException {
        String text = "vilScript Demo() { main() = : { if (true) { String local; Integer n = local.len|; } } }";
        Document document = new Document(text.replace("|", ""));
        ICompletionProposal proposal = getVilProposals(document, text.indexOf('|')).stream()
            .filter(p -> p.getDisplayString().startsWith("length(")).findFirst()
            .orElseThrow(() -> new AssertionError("Missing String.length proposal"));
        proposal.apply(document);
        Assert.assertEquals(text.replace("len|", "length()"), document.get());
    }

    /**
     * Checks that script-body completion still offers a rule in a script without parameters.
     *
     * @throws IOException if the test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilScriptBody() throws IOException, ReflectiveOperationException {
        String text = "vilScript Demo() { | }";
        Document document = new Document(text.replace("|", ""));
        List<String> proposals = getVilProposals(document, text.indexOf('|')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(proposals.toString(), proposals.contains("main"));
        Assert.assertTrue(proposals.toString(), proposals.contains("compound"));
    }

    /**
     * Checks replacements in the actual VIL editor, including existing statement terminators.
     *
     * @throws IOException if a test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilExpressionTemplates() throws IOException, ReflectiveOperationException {
        String body = "vilScript Demo() { main() = : { ";
        String command = "execute <Command>(<ArgumentList>)";
        checkVilCompletion(body + "exe| } }", "exe|", command + ";");
        checkVilCompletion(body + "exe|; } }", "exe|", command);
        checkVilCompletion(body + "Integer result = exe|; } }", "exe|", command);
        checkVilCompletion(body + "jo| } }", "jo|", "join(<Left> : <First>, <Right> : <Second>);");
        checkVilCompletion(body + "ins| } }", "ins|", "instantiate <ProjectVariableName>(<ArgumentList>);");
        checkVilCompletion("requireVTL \"Demo\" wi|;", "wi|", "with (version >= v<VersionNumber>)");
    }

    /**
     * Checks visible names in expression slots shared by control flow, iteration and assignments.
     *
     * @throws IOException if a test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilExpressionScopes() throws IOException, ReflectiveOperationException {
        for (String statement : List.of("if (inp|) {}", "while (inp|) {}", "for (x : inp|) {}",
            "map(x = inp|) {};", "result = inp|;", "join(a : inp|, b : other);")) {
            checkVilCompletion("vilScript Demo() { main(Boolean input) = : { " + statement + " } }", "inp|", "input");
        }
    }

    /**
     * Checks completion inside partially written VIL constructs.
     *
     * @throws IOException if a test script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testVilBindings() throws IOException, ReflectiveOperationException {
        String body = "vilScript Demo(Project target) { main() = : { ";
        checkVilCompletion(body + "instantiate tar|(); } }", "tar|", "target");
        checkVilCompletion(body + "for (Str| item : items) {} } }", "Str|", "String");
        checkVilCompletion(body + "join(first : a, second : b) with (sec|); } }", "sec|", "second");
        checkVilCompletion(body + "join(exclude first : a, second : b) with (fir|); } }", "fir|", "first");
        checkVilCompletion(body + "map(Str| item = items) {}; } }", "Str|", "String");
        checkVilCompletion("vilScript Demo() {} vil|", "vil|", "vilScript <ScriptName>() {\n}");
    }

    /**
     * Applies matching proposals to fresh documents to verify the exact replacement range.
     *
     * @param text the script with the caret marked by a vertical bar
     * @param prefix the typed prefix including the caret
     * @param replacement the expected insertion
     * @throws IOException if the script cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static void checkVilCompletion(String text, String prefix, String replacement)
        throws IOException, ReflectiveOperationException {
        Document document = new Document(text.replace("|", ""));
        List<ICompletionProposal> proposals = getVilProposals(document, text.indexOf('|'));
        for (ICompletionProposal proposal : proposals) {
            Document copy = new Document(document.get());
            proposal.apply(copy);
            if (text.replace(prefix, replacement).equals(copy.get())) {
                return;
            }
        }
        Assert.fail(text + " missing " + replacement + " in "
            + proposals.stream().map(ICompletionProposal::getDisplayString).toList());
    }

    /**
     * Checks the VTL header at the start of an empty or existing document.
     *
     * @throws IOException if a test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testTemplateHeader() throws IOException, ReflectiveOperationException {
        for (String text : List.of("", "\ntemplate Demo() {}")) {
            List<String> labels = getProposals(new Document(text), 0).stream()
                .map(ICompletionProposal::getDisplayString).toList();
            Assert.assertTrue(labels.toString(), labels.contains("import"));
            Assert.assertTrue(labels.toString(), labels.contains("advice"));
            Assert.assertTrue(labels.toString(), labels.contains("template"));
            Assert.assertFalse(labels.toString(), labels.contains("def"));
        }
    }

    /**
     * Checks top-level boundaries and header ordering without invoking the statement parser.
     *
     * @throws IOException if a test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testTemplateBoundaries() throws IOException, ReflectiveOperationException {
        String header = "import Common;\n@advice(Model)\n";
        String start = header + "template Demo() {\n";
        String text = start + "    // comment\n}";
        List<String> labels = getProposals(new Document(text), header.length()).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(labels.toString(), labels.contains("advice"));
        Assert.assertFalse(labels.toString(), labels.contains("import"));
        labels = getProposals(new Document(text), start.length()).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(labels.toString(), labels.contains("def"));
        Assert.assertTrue(labels.toString(), labels.contains("version"));
        Assert.assertTrue(getProposals(new Document(text), text.indexOf("comment") + 2).isEmpty());
        Assert.assertTrue(getProposals(new Document(text), text.length()).isEmpty());
    }

    /**
     * Checks insertion of a new definition before the closing brace, including a partial prefix.
     *
     * @throws IOException if a test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testTemplateDefinition() throws IOException, ReflectiveOperationException {
        for (String prefix : List.of("", "de")) {
            String start = "template Demo() {\n    def existing() { 'ok' }\n    ";
            Document document = new Document(start + prefix + "\n}");
            List<ICompletionProposal> proposals = getProposals(document, start.length() + prefix.length());
            ICompletionProposal def = proposals.stream().filter(p -> "def".equals(p.getDisplayString())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing def for " + document.get()));
            def.apply(document);
            Assert.assertEquals(start + "def <name> () {\n    }\n}", document.get());
        }
    }

    /**
     * Checks that an empty nested block inherits variables from enclosing scopes.
     *
     * @throws IOException if the test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testNestedTemplateBody() throws IOException, ReflectiveOperationException {
        String text = String.join("\n",
            "template Demo() {",
            "    def main() {",
            "        String outer = \"outer\";",
            "        if (true) {",
            "            String parent = \"parent\";",
            "            if (true) {",
            "                |",
            "                String later = \"later\";",
            "            }",
            "        } else {",
            "            String sibling = \"sibling\";",
            "        }",
            "    }",
            "}");
        Document document = new Document(text.replace("|", ""));
        List<String> proposals = getProposals(document, text.indexOf('|')).stream()
            .map(ICompletionProposal::getDisplayString).toList();
        Assert.assertTrue(proposals.toString(), proposals.contains("outer : String"));
        Assert.assertTrue(proposals.toString(), proposals.contains("parent : String"));
        Assert.assertFalse(proposals.toString(), proposals.contains("later : String"));
        Assert.assertFalse(proposals.toString(), proposals.contains("sibling : String"));
    }

    /**
     * Checks the typed prefix in an incomplete nested statement.
     *
     * @throws IOException if the test template cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    @Test(timeout = 10000)
    public void testIncompleteNestedStatement() throws IOException, ReflectiveOperationException {
        String text = "template Demo() { def main() { String outer; if (true) { ou| } } }";
        Document document = new Document(text.replace("|", ""));
        List<ICompletionProposal> proposals = getProposals(document, text.indexOf('|'));
        Assert.assertEquals(1, proposals.size());
        Assert.assertEquals("outer : String", proposals.get(0).getDisplayString());
        proposals.get(0).apply(document);
        Assert.assertEquals(text.replace("ou|", "outer"), document.get());
    }

    /**
     * Collects proposals from the VTL editor's bound context factory and provider.
     *
     * @param document the template text
     * @param offset the cursor offset
     * @return the completion proposals
     * @throws IOException if the test resource cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static List<ICompletionProposal> getProposals(Document document, int offset)
        throws IOException, ReflectiveOperationException {
        Injector injector = TemplatelangActivator.getInstance().getInjector(
            TemplatelangActivator.DE_UNI_HILDESHEIM_SSE_VIL_TEMPLATELANG_TEMPLATELANG);
        return getProposals(injector, "vtl", document, offset);
    }

    /**
     * Collects proposals from the VIL editor bindings.
     *
     * @param document the script text
     * @param offset the cursor offset
     * @return the completion proposals
     * @throws IOException if the test resource cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static List<ICompletionProposal> getVilProposals(Document document, int offset)
        throws IOException, ReflectiveOperationException {
        Injector injector = BuildlangActivator.getInstance().getInjector(
            BuildlangActivator.DE_UNI_HILDESHEIM_SSE_VIL_BUILDLANG_VILBUILDLANGUAGE);
        return getProposals(injector, "vil", document, offset);
    }

    /**
     * Collects proposals from the IVML editor bindings without registering the project on disk.
     *
     * @param document the project text
     * @param offset the cursor offset
     * @return the completion proposals
     * @throws IOException if the test resource cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static List<ICompletionProposal> getIvmlProposals(Document document, int offset)
        throws IOException, ReflectiveOperationException {
        Injector injector = IvmlActivator.getInstance().getInjector(IvmlActivator.DE_UNI_HILDESHEIM_SSE_IVML);
        return getProposals(injector, "ivml", document, offset);
    }

    /**
     * Runs the editor's bound completion factory and proposal provider.
     *
     * @param injector the editor injector
     * @param extension the language's file extension
     * @param document the document to complete
     * @param offset the cursor offset
     * @return the completion proposals
     * @throws IOException if the test resource cannot be loaded
     * @throws ReflectiveOperationException if the headless image helper cannot be installed
     */
    private static List<ICompletionProposal> getProposals(Injector injector, String extension, Document document,
        int offset) throws IOException, ReflectiveOperationException {
        IResourceFactory resources = injector.getInstance(IResourceFactory.class);
        XtextResource resource = (XtextResource) resources.createResource(URI.createURI("memory:/Demo." + extension));
        resource.load(new ByteArrayInputStream(document.get().getBytes(StandardCharsets.UTF_8)), Map.of());
        ContentAssistContext.Factory factory = injector.getInstance(ContentAssistContext.Factory.class);
        ContentAssistContext[] contexts = factory.create(createViewer(document, offset), offset, resource);
        IContentProposalProvider provider = injector.getInstance(IContentProposalProvider.class);
        replaceImageHelpers(provider);
        List<ICompletionProposal> proposals = new ArrayList<>();
        ICompletionProposalAcceptor acceptor = new ICompletionProposalAcceptor() {
            @Override
            public void accept(ICompletionProposal proposal) {
                proposals.add(proposal);
            }

            @Override
            public boolean canAcceptMoreProposals() {
                return true;
            }
        };
        for (ContentAssistContext context : contexts) {
            provider.createProposals(context, acceptor);
        }
        return proposals;
    }

    /**
     * Replaces the image helpers in the provider and its base classes for headless tests.
     *
     * @param provider the injected proposal provider
     * @throws IllegalAccessException if a helper cannot be replaced
     */
    private static void replaceImageHelpers(IContentProposalProvider provider) throws IllegalAccessException {
        // Xtext requests keyword icons through the label provider, bypassing IImageHelper.
        if (provider instanceof AbstractContentProposalProvider proposals) {
            proposals.setLabelProvider(new LabelProvider());
        }
        Class<?> type = provider.getClass();
        while (type != null) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == IImageHelper.class) {
                    field.setAccessible(true);
                    field.set(provider, new IImageHelper.NullImageHelper());
                }
            }
            type = type.getSuperclass();
        }
    }

    /**
     * Provides the document and selection required by the context factory.
     *
     * @param document the parsed text
     * @param offset the cursor offset
     * @return the viewer
     */
    private static ITextViewer createViewer(Document document, int offset) {
        return (ITextViewer) Proxy.newProxyInstance(ITextViewer.class.getClassLoader(),
            new Class<?>[] {ITextViewer.class}, (proxy, method, args) -> {
                if ("getDocument".equals(method.getName())) {
                    return document;
                }
                if ("getSelectedRange".equals(method.getName())) {
                    return new Point(offset, 0);
                }
                if ("getSelectionProvider".equals(method.getName())) {
                    return Proxy.newProxyInstance(ISelectionProvider.class.getClassLoader(),
                        new Class<?>[] {ISelectionProvider.class},
                        (selectionProxy, selectionMethod, selectionArgs) -> new TextSelection(document, offset, 0));
                }
                throw new UnsupportedOperationException(method.getName());
            });
    }
}
