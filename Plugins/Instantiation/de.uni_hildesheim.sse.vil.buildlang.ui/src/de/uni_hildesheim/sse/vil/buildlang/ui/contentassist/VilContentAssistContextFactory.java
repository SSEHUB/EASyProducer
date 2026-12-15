package de.uni_hildesheim.sse.vil.buildlang.ui.contentassist;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.xtext.Assignment;
import org.eclipse.xtext.nodemodel.ILeafNode;
import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.editor.contentassist.ContentAssistContext;
import org.eclipse.xtext.ui.editor.contentassist.antlr.DelegatingContentAssistContextFactory;

import com.google.inject.Inject;

import de.uni_hildesheim.sse.vil.buildlang.services.VilBuildLanguageGrammarAccess;
import de.uni_hildesheim.sse.vil.buildlang.vilBuildLanguage.RuleElement;
import de.uni_hildesheim.sse.vil.buildlang.vilBuildLanguage.RuleElementBlock;
import de.uni_hildesheim.sse.vil.expressions.expressionDsl.VariableDeclaration;
import net.ssehub.easy.dslCore.ui.contentAssist.AbstractStatementContentAssistContextFactory;

/** Uses the runtime parse tree to find rule-body and initializer completion contexts. */
public class VilContentAssistContextFactory extends AbstractStatementContentAssistContextFactory {

    @Inject
    private VilBuildLanguageGrammarAccess grammar;

    @Inject
    private DelegatingContentAssistContextFactory standard;

    @Override
    protected EObject findCompletionModel(ILeafNode previous, int offset) {
        EObject model = NodeModelUtils.findActualSemanticObjectFor(previous);
        if (model instanceof RuleElementBlock && "{".equals(previous.getText())) {
            return model;
        }
        if (model instanceof VariableDeclaration && "=".equals(previous.getText())) {
            return model;
        }
        while (model != null) {
            if (model instanceof RuleElement element && element.eContainer() instanceof RuleElementBlock block) {
                INode node = NodeModelUtils.findActualNodeFor(element);
                return node != null && node.getEndOffset() <= offset ? block : null;
            }
            model = model.eContainer();
        }
        return null;
    }

    @Override
    protected Assignment getCompletionAssignment(EObject model) {
        if (model instanceof VariableDeclaration) {
            return grammar.getVariableDeclarationAccess().getExpressionAssignment_3_1();
        }
        return grammar.getRuleElementBlockAccess().getElementsAssignment_2();
    }

    @Override
    protected ContentAssistContext[] createFallbackContexts(ITextViewer viewer, int offset, XtextResource resource) {
        return standard.create(viewer, offset, resource);
    }
}
