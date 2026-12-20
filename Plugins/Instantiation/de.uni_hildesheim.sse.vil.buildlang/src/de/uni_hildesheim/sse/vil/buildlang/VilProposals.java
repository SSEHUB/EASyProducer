package de.uni_hildesheim.sse.vil.buildlang;

import java.util.List;

import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;

import de.uni_hildesheim.sse.vil.expressions.expressionDsl.Call;
import de.uni_hildesheim.sse.vil.expressions.expressionDsl.NamedArgument;

/** Grammar templates and argument selection usable without an Eclipse workbench. */
public final class VilProposals {

    public static final String MAP_EXPRESSION = "map(<Variable> : <Expression>) { }";
    public static final String VERSION_SPEC = "with (version >= v<VersionNumber>)";
    public static final List<String> MAPS = List.of(MAP_EXPRESSION,
        "map(<Type> <Variable> = <Expression>) { }");
    public static final List<String> JOINS = List.of(
        "join(<Left> : <First>, <Right> : <Second>)",
        "join(<Left> : <First>, <Right> : <Second>) with (<Condition>)",
        "join(exclude <Left> : <First>, <Right> : <Second>) with (<Condition>)",
        "join(<Left> : <First>, exclude <Right> : <Second>) with (<Condition>)");
    public static final String EXECUTE = "execute <Command>(<ArgumentList>)";
    public static final String REQUIRE_TEMPLATE = "requireVTL \"<Template>\" " + VERSION_SPEC + ";";
    public static final List<String> INSTANTIATIONS = List.of(
        "instantiate <ProjectVariableName>(<ArgumentList>)",
        "instantiate <ProjectVariableName>(<ArgumentList>) " + VERSION_SPEC,
        "instantiate \"<RuleName>\"(<ArgumentList>)",
        "instantiate \"<RuleName>\"(<ArgumentList>) " + VERSION_SPEC);

    public static final List<String> DECLARATIONS = List.of(
        "compound <Name> {\n}", "abstract compound <Name> {\n}",
        "compound <Name> refines <Parent> {\n}", "typedef <Name> <Type>;", "const <Type> <Name> = <Value>;",
        "<Type> <Name>;", "<Type> <RuleName>(<Type> <Parameter>) = : {\n}",
        "<RuleName>() = <Postcondition> : <Precondition> {\n}", ": {\n}",
        "protected <RuleName>() = : {\n}", "@<Annotation> <RuleName>() = : {\n}");

    public static final List<String> CONTROL_FLOW = List.of(
        "if (<Condition>) {\n}", "if (<Condition>) {\n} else {\n}",
        "for (<Variable> : <Collection>) {\n}", "for (<Type> <Variable> = <Collection>) {\n}",
        "while (<Condition>) {\n}");

    private VilProposals() {
    }

    /**
     * Finds the positional argument under the caret, ignoring arguments to its right.
     *
     * @param call the enclosing call
     * @param offset the start of completion
     * @return the index or -1 for named arguments
     */
    public static int argumentIndex(Call call, int offset) {
        int index = 0;
        if (call.getParam() != null) {
            for (NamedArgument argument : call.getParam().getParam()) {
                INode node = NodeModelUtils.getNode(argument);
                if (node == null || node.getOffset() > offset) {
                    break;
                }
                if (argument.getName() != null) {
                    return -1;
                }
                if (node.getEndOffset() < offset) {
                    index++;
                }
            }
        }
        return index;
    }
}
