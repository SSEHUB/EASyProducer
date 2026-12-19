package test.de.uni_hildesheim.sse.vil.templatelang;

import java.io.StringReader;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.xtext.parser.IParseResult;
import org.eclipse.xtext.parser.IParser;
import org.junit.Assert;
import org.junit.Test;

import de.uni_hildesheim.sse.vil.buildlang.VilBuildLanguageStandaloneSetup;
import de.uni_hildesheim.sse.vil.buildlang.VilProposals;
import de.uni_hildesheim.sse.vil.expressions.expressionDsl.Call;

/** Checks VIL proposals against the standalone grammar. */
public class VilBuildLanguageProposalProviderTest {

    private static final IParser PARSER = new VilBuildLanguageStandaloneSetup()
        .createInjectorAndDoEMFRegistration().getInstance(IParser.class);

    /**
     * Parses a completed template.
     * @param source the script
     * @return the parsed root
     */
    private EObject parse(String source) {
        IParseResult result = PARSER.parse(new StringReader(source));
        Assert.assertFalse(source + result.getSyntaxErrors(), result.hasSyntaxErrors());
        return result.getRootASTElement();
    }

    /** Checks the mandatory template restriction. */
    @Test
    public void testRequire() {
        parse(VilProposals.REQUIRE_TEMPLATE.replace("<Template>", "demo")
            .replace("<VersionNumber>", "1.0") + " vilScript Sample() {}");
    }

    /** Checks the iterator and separator in the map template. */
    @Test
    public void testMap() {
        String map = VilProposals.MAP_EXPRESSION.replace("<Variable>", "item")
            .replace("<Expression>", "items");
        parse("vilScript Sample() { run() = : { " + map + "; } }");
    }

    /** Checks quoted rules and project references with and without versions. */
    @Test
    public void testInstantiate() {
        Assert.assertEquals(4, VilProposals.INSTANTIATIONS.size());
        for (String template : VilProposals.INSTANTIATIONS) {
            String call = template.replace("<RuleName>", "build").replace("<ProjectVariableName>", "target")
                .replace("<ArgumentList>", "source").replace("<VersionNumber>", "1.0");
            parse("vilScript Sample() { run() = : { " + call + "; } }");
        }
    }

    /** Checks the caret inside a call that already has multiple arguments. */
    @Test
    public void testArgumentPositions() {
        String source = "vilScript Sample() { run() = : { process(first, second, third); } }";
        var elements = parse(source).eAllContents();
        while (elements.hasNext()) {
            if (elements.next() instanceof Call call) {
                Assert.assertEquals(0, VilProposals.argumentIndex(call, source.indexOf("first")));
                Assert.assertEquals(1, VilProposals.argumentIndex(call, source.indexOf("second")));
                Assert.assertEquals(2, VilProposals.argumentIndex(call, source.indexOf("third")));
                return;
            }
        }
        Assert.fail("Missing call");
    }

    /** Checks all script-level declaration skeletons. */
    @Test
    public void testDeclarations() {
        for (String template : VilProposals.DECLARATIONS) {
            String declaration = template.replace("<Value>", "1").replace("<Type>", "Integer")
                .replaceAll("<([A-Za-z]+)>", "$1");
            parse("vilScript Sample() { " + declaration + " }");
        }
    }

    /** Checks conditional and loop skeletons inside a rule. */
    @Test
    public void testControlFlow() {
        for (String template : VilProposals.CONTROL_FLOW) {
            String statement = template.replace("<Condition>", "true").replace("<Variable>", "item")
                .replace("<Collection>", "items");
            parse("vilScript Sample() { run() = : { " + statement + " } }");
        }
    }
}
