package de.uni_hildesheim.sse.vil.buildlang;

import java.util.List;

import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;

import de.uni_hildesheim.sse.vil.expressions.expressionDsl.Call;
import de.uni_hildesheim.sse.vil.expressions.expressionDsl.NamedArgument;

/** Grammar templates and argument selection usable without an Eclipse workbench. */
public final class VilProposals {

    public static final String MAP_EXPRESSION = "map(<Variable> : <Expression>) { }";
    public static final String REQUIRE_TEMPLATE = "requireVTL \"<Template>\" with (version >= v<VersionNumber>);";
    public static final List<String> INSTANTIATIONS = List.of(
        "instantiate <ProjectVariableName>(<ArgumentList>)",
        "instantiate <ProjectVariableName>(<ArgumentList>) with (version >= v<VersionNumber>)",
        "instantiate \"<RuleName>\"(<ArgumentList>)",
        "instantiate \"<RuleName>\"(<ArgumentList>) with (version >= v<VersionNumber>)");

    public static final List<String> DECLARATIONS = List.of(
        "compound <Name> {\n}", "abstract compound <Name> {\n}",
        "compound <Name> refines <Parent> {\n}", "typedef <Name> <Type>;", "const <Type> <Name> = <Value>;",
        "protected <RuleName>() = : {\n}", "@<Annotation> <RuleName>() = : {\n}");

    public static final List<String> CONTROL_FLOW = List.of(
        "if (<Condition>) {\n}", "if (<Condition>) {\n} else {\n}",
        "for (<Variable> : <Collection>) {\n}", "while (<Condition>) {\n}");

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
