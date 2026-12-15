package de.uni_hildesheim.sse.ui.contentassist;

import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.xtext.AbstractRule;
import org.eclipse.xtext.Assignment;
import org.eclipse.xtext.GrammarUtil;
import org.eclipse.xtext.nodemodel.ILeafNode;
import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.editor.contentassist.ContentAssistContext;
import org.eclipse.xtext.ui.editor.contentassist.antlr.DelegatingContentAssistContextFactory;

import com.google.inject.Inject;

import de.uni_hildesheim.sse.ivml.BlockExpression;
import de.uni_hildesheim.sse.ivml.Call;
import de.uni_hildesheim.sse.ivml.Eval;
import de.uni_hildesheim.sse.ivml.ExpressionAccess;
import de.uni_hildesheim.sse.ivml.VariableDeclarationPart;
import de.uni_hildesheim.sse.services.IvmlGrammarAccess;
import net.ssehub.easy.dslCore.ui.contentAssist.AbstractStatementContentAssistContextFactory;

/** Reconstructs expression completion contexts from the IVML editor's runtime parse tree. */
public class IvmlContentAssistContextFactory extends AbstractStatementContentAssistContextFactory {

    private static final Set<String> EXPRESSION_TOKENS = Set.of("(", ",", "in", "then", "else", "|",
        "and", "or", "xor", "implies", "iff", "not", "+", "-", "*", "/", "==", "!=", "<>", "<", ">", "<=", ">=");
    private static final Set<String> EXPRESSION_RULES = Set.of("FeatureCall", "ContainerOp", "Declarator",
        "ArgumentList");
    private static final Set<String> ASSIGNMENT_RULES = Set.of("VariableDeclarationPart", "AssignmentOperator",
        "LetExpression", "OpDefStatement", "ExpressionListEntry", "Declaration", "OpDefParameter",
        "AttrAssignmentPart");

    @Inject
    private IvmlGrammarAccess grammar;

    @Inject
    private DelegatingContentAssistContextFactory standard;

    @Override
    protected EObject findCompletionModel(ILeafNode previous, int offset) {
        EObject model = NodeModelUtils.findActualSemanticObjectFor(previous);
        String token = previous.getText();
        if ("{".equals(token) && (model instanceof Eval || model instanceof BlockExpression)) {
            return model;
        }
        if (".".equals(token) || "->".equals(token)) {
            return getAccessAtToken(previous, model);
        }
        String rule = getRuleName(previous);
        if ("=".equals(token) && ASSIGNMENT_RULES.contains(rule)) {
            return model;
        }
        boolean startsExpression = rule.endsWith("Expression") || rule.endsWith("Operator")
            || EXPRESSION_RULES.contains(rule);
        return startsExpression && EXPRESSION_TOKENS.contains(token) ? model : null;
    }

    /**
     * Checks that the parser created an access for this token in a chain.
     *
     * @param token the access token
     * @param model the semantic element associated with the token
     * @return the access model when it belongs to that token
     */
    private static EObject getAccessAtToken(ILeafNode token, EObject model) {
        if (model instanceof ExpressionAccess || model instanceof Call) {
            INode node = NodeModelUtils.getNode(model);
            if (node != null && node.getOffset() == token.getOffset()) {
                return model;
            }
        }
        return null;
    }

    @Override
    protected String getRecoveryText(String text, int start, int offset) {
        String before = text.substring(0, start).stripTrailing();
        if (before.endsWith(".")) {
            return text.substring(0, start) + "__completion" + text.substring(offset);
        }
        if (before.endsWith("->")) {
            return text.substring(0, start) + "__completion()" + text.substring(offset);
        }
        return super.getRecoveryText(text, start, offset);
    }

    /**
     * Finds the parser rule containing the token.
     *
     * @param node the token before the prefix
     * @return the parser rule name, or an empty string if no rule is available
     */
    private static String getRuleName(ILeafNode node) {
        AbstractRule rule = node.getGrammarElement() == null ? null
            : GrammarUtil.containingRule(node.getGrammarElement());
        return rule == null ? "" : rule.getName();
    }

    @Override
    protected Assignment getCompletionAssignment(EObject model) {
        if (model instanceof ExpressionAccess) {
            return grammar.getExpressionAccessAccess().getNameAssignment_1();
        }
        if (model instanceof Call call) {
            INode node = NodeModelUtils.getNode(call);
            return node != null && node.getText().stripLeading().startsWith("->")
                ? grammar.getCallAccess().getContainerOpAssignment_1_1()
                : grammar.getCallAccess().getCallAssignment_0_1();
        }
        if (model instanceof VariableDeclarationPart) {
            return grammar.getVariableDeclarationPartAccess().getDefaultAssignment_1_1();
        }
        return grammar.getLiteralAccess().getValAssignment();
    }

    @Override
    protected ContentAssistContext[] createFallbackContexts(ITextViewer viewer, int offset, XtextResource resource) {
        return standard.create(viewer, offset, resource);
    }
}
