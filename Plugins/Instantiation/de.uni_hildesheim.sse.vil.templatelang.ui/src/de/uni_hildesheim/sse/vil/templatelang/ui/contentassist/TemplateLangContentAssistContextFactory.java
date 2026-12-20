package de.uni_hildesheim.sse.vil.templatelang.ui.contentassist;

import java.util.List;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.Region;
import org.eclipse.swt.graphics.Point;
import org.eclipse.xtext.Assignment;
import org.eclipse.xtext.nodemodel.ICompositeNode;
import org.eclipse.xtext.nodemodel.ILeafNode;
import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.editor.contentassist.ContentAssistContext;
import org.eclipse.xtext.ui.editor.contentassist.PrefixMatcher;

import com.google.inject.Inject;
import com.google.inject.Provider;

import de.uni_hildesheim.sse.vil.templatelang.services.TemplateLangGrammarAccess;
import de.uni_hildesheim.sse.vil.templatelang.templateLang.Stmt;
import de.uni_hildesheim.sse.vil.templatelang.templateLang.StmtBlock;
import net.ssehub.easy.dslCore.ui.contentAssist.AbstractStatementContentAssistContextFactory;

/**
 * Supplies VTL header, declaration and statement completion from the editor's runtime parse tree.
 */
public class TemplateLangContentAssistContextFactory extends AbstractStatementContentAssistContextFactory {

    @Inject
    private TemplateLangGrammarAccess grammar;

    @Inject
    private Provider<ContentAssistContext.Builder> builders;

    @Inject
    private PrefixMatcher matcher;

    @Override
    protected ContentAssistContext[] createFallbackContexts(ITextViewer viewer, int offset, XtextResource resource) {
        ICompositeNode root = resource.getParseResult().getRootNode();
        String text = root.getText();
        int start = offset;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        INode previous = root;
        int pos = start;
        while (pos > 0) {
            ILeafNode leaf = NodeModelUtils.findLeafNodeAtOffset(root, pos - 1);
            if (!leaf.isHidden()) {
                previous = leaf;
                break;
            }
            if (!leaf.getText().isBlank() && pos < leaf.getEndOffset()) {
                return new ContentAssistContext[0];
            }
            pos = leaf.getTotalOffset();
        }
        EObject unit = resource.getParseResult().getRootASTElement();
        ContentAssistContext.Builder context = builders.get();
        if (!acceptTopLevel(context, unit, previous, start)) {
            return new ContentAssistContext[0];
        }
        Point selection = viewer.getSelectedRange();
        int length = selection.x == offset ? Math.min(selection.y, text.length() - offset) : 0;
        INode current = offset == 0 ? root : NodeModelUtils.findLeafNodeAtOffset(root, offset - 1);
        context.setViewer(viewer).setOffset(offset).setResource(resource).setRootNode(root).setRootModel(unit)
            .setCurrentNode(current).setLastCompleteNode(previous).setCurrentModel(unit).setPreviousModel(unit)
            .setMatcher(matcher).setPrefix(text.substring(start, offset))
            .setReplaceRegion(new Region(start, offset - start + length))
            .setSelectedText(text.substring(offset, offset + length));
        return new ContentAssistContext[] {context.toContext()};
    }

    /**
     * Dispatches only the header or member assignments that may follow the previous top-level element.
     *
     * @param context the context under construction
     * @param unit the template, possibly absent in an empty document
     * @param previous the previous visible token, or the root at the beginning
     * @param start the start of the prefix
     * @return whether the caret is at a top-level boundary
     */
    private boolean acceptTopLevel(ContentAssistContext.Builder context, EObject unit, INode previous, int start) {
        var rules = grammar.getLanguageUnitAccess();
        if (previous.getGrammarElement() == rules.getLeftCurlyBracketKeyword_11()) {
            context.accept(rules.getVersionAssignment_12());
            context.accept(rules.getElementsAssignment_13_3());
            return true;
        }
        String feature = null;
        if (previous instanceof ILeafNode) {
            EObject child = NodeModelUtils.findActualSemanticObjectFor(previous);
            while (child != null && child.eContainer() != unit) {
                child = child.eContainer();
            }
            if (child == null || child.eContainingFeature() == null) {
                return false;
            }
            INode node = NodeModelUtils.findActualNodeFor(child);
            if (node == null || node.getEndOffset() > start) {
                return false;
            }
            feature = child.eContainingFeature().getName();
        }
        if (rules.getElementsAssignment_13_3().getFeature().equals(feature)
            || rules.getVersionAssignment_12().getFeature().equals(feature)) {
            context.accept(rules.getElementsAssignment_13_3());
            return true;
        }

        // Header declarations are ordered. Only imports, extensions and advices may repeat.
        List<Assignment> header = List.of(rules.getImportsAssignment_0(), rules.getJavaExtsAssignment_1(),
            rules.getAdvicesAssignment_2(), rules.getIndentAssignment_3(), rules.getFormattingAssignment_4());
        boolean eligible = feature == null;
        for (Assignment assignment : header) {
            if (eligible) {
                context.accept(assignment);
            } else if (assignment.getFeature().equals(feature)) {
                eligible = true;
                if ("*".equals(assignment.getCardinality())) {
                    context.accept(assignment);
                }
            }
        }
        if (!eligible) {
            return false;
        }
        context.accept(rules.getTemplateKeyword_5());
        return true;
    }

    @Override
    protected Assignment getCompletionAssignment(EObject model) {
        return grammar.getStmtBlockAccess().getStmtsAssignment_2();
    }

    /**
     * Finds the statement block that can accept another statement at this position.
     *
     * @param previous the preceding token
     * @param offset the position before the prefix
     * @return the innermost eligible block
     */
    @Override
    protected EObject findCompletionModel(ILeafNode previous, int offset) {
        EObject element = NodeModelUtils.findActualSemanticObjectFor(previous);
        if (element instanceof StmtBlock block && "{".equals(previous.getText())) {
            return block;
        }
        while (element != null) {
            if (element instanceof Stmt stmt && stmt.eContainer() instanceof StmtBlock block) {
                INode node = NodeModelUtils.findActualNodeFor(stmt);
                return node != null && node.getEndOffset() <= offset ? block : null;
            }
            element = element.eContainer();
        }
        return null;
    }
}
