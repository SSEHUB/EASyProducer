package net.ssehub.easy.dslCore.ui.contentAssist;

import java.io.StringReader;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.Region;
import org.eclipse.swt.graphics.Point;
import org.eclipse.xtext.Assignment;
import org.eclipse.xtext.nodemodel.ICompositeNode;
import org.eclipse.xtext.nodemodel.ILeafNode;
import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;
import org.eclipse.xtext.parser.IParseResult;
import org.eclipse.xtext.resource.XtextResource;
import org.eclipse.xtext.ui.editor.contentassist.ContentAssistContext;
import org.eclipse.xtext.ui.editor.contentassist.PrefixMatcher;

import com.google.inject.Inject;
import com.google.inject.Provider;

/**
 * Supplies statement completion from the editor's runtime parse tree.
 */
public abstract class AbstractStatementContentAssistContextFactory implements ContentAssistContext.Factory {

    @Inject
    private Provider<ContentAssistContext.Builder> builders;

    @Inject
    private PrefixMatcher matcher;

    @Override
    public ContentAssistContext[] create(ITextViewer viewer, int offset, XtextResource resource) {
        IParseResult parse = resource.getParseResult();
        if (parse == null || offset < 0) {
            return new ContentAssistContext[0];
        }
        String text = parse.getRootNode().getText();
        if (offset > text.length()) {
            return new ContentAssistContext[0];
        }
        int start = identifierStart(text, offset);
        ContentAssistContext context = createStatementContext(viewer, resource, offset, start, text, parse);
        if (context == null && parse.hasSyntaxErrors()) {
            String recoveryText = getRecoveryText(text, start, offset);
            if (recoveryText != null) {
                IParseResult recovered = resource.getParser().parse(new StringReader(recoveryText));
                context = createStatementContext(viewer, resource, offset, start, text, recovered);
            }
        }
        if (context == null) {
            return createFallbackContexts(viewer, offset, resource);
        }
        return new ContentAssistContext[] {context};
    }

    /**
     * Supplies temporary parser input while retaining offsets before the prefix.
     *
     * @param text the editor text
     * @param start the start of the identifier prefix
     * @param offset the caret offset
     * @return the text to parse for recovery, or {@code null} if recovery is inapplicable
     */
    protected String getRecoveryText(String text, int start, int offset) {
        return start < offset ? text.substring(0, start) + " ".repeat(offset - start) + text.substring(offset) : null;
    }

    /**
     * Builds the statement completion context from a runtime parse.
     *
     * @param viewer the editor viewer
     * @param resource the original editor resource
     * @param offset the cursor offset
     * @param start the start of the identifier prefix
     * @param text the editor text
     * @param parse the parse from which to read the scope
     * @return the statement context, if a block can accept a statement here
     */
    private ContentAssistContext createStatementContext(ITextViewer viewer, XtextResource resource, int offset,
        int start, String text, IParseResult parse) {
        ICompositeNode root = parse.getRootNode();
        ILeafNode previous = previousVisibleLeaf(root, start);
        if (previous == null || previous.getEndOffset() > start) {
            return null;
        }
        EObject model = findCompletionModel(previous, start);
        if (model == null) {
            return null;
        }
        Point selection = viewer.getSelectedRange();
        int selectedLength = selection.x == offset ? Math.min(selection.y, text.length() - offset) : 0;
        ICompositeNode originalRoot = resource.getParseResult().getRootNode();
        int tokenOffset = start < offset || offset == text.length() ? offset - 1 : offset;
        INode current = NodeModelUtils.findLeafNodeAtOffset(originalRoot, tokenOffset);
        ContentAssistContext.Builder context = builders.get().setViewer(viewer).setOffset(offset)
            .setResource(resource).setRootNode(root).setRootModel(parse.getRootASTElement())
            .setCurrentNode(current).setLastCompleteNode(previous)
            .setCurrentModel(model).setPreviousModel(model).setMatcher(matcher)
            .setPrefix(text.substring(start, offset))
            .setReplaceRegion(new Region(start, offset - start + selectedLength))
            .setSelectedText(text.substring(offset, offset + selectedLength));
        context.accept(getCompletionAssignment(model));
        return context.toContext();
    }

    /**
     * Finds the start of the identifier prefix being completed.
     *
     * @param text the editor text
     * @param offset the cursor offset
     * @return the start of the prefix
     */
    private static int identifierStart(String text, int offset) {
        int start = offset;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        return start;
    }

    /**
     * Finds the nearest preceding token, skipping complete whitespace and comment nodes.
     *
     * @param root the syntax root
     * @param offset the position before the prefix
     * @return the preceding token, if the position is outside comments
     */
    private static ILeafNode previousVisibleLeaf(ICompositeNode root, int offset) {
        ILeafNode leaf = offset > 0 ? NodeModelUtils.findLeafNodeAtOffset(root, offset - 1) : null;
        while (leaf != null && leaf.isHidden()) {
            if (!leaf.getText().isBlank() && offset < leaf.getEndOffset()) {
                return null;
            }
            int before = leaf.getTotalOffset() - 1;
            leaf = before >= 0 ? NodeModelUtils.findLeafNodeAtOffset(root, before) : null;
        }
        return leaf;
    }

    /**
     * Finds the semantic context that accepts a proposal at the caret.
     *
     * @param previous the preceding visible token
     * @param offset the position before the prefix
     * @return the semantic context, or {@code null} if this position is handled by the fallback
     */
    protected abstract EObject findCompletionModel(ILeafNode previous, int offset);

    /**
     * Returns the grammar assignment to complete for the semantic context.
     *
     * @param model the completion model
     * @return the assignment to dispatch to the proposal provider
     */
    protected abstract Assignment getCompletionAssignment(EObject model);

    /**
     * Computes proposals at positions handled by the standard context factory, if enabled by the language.
     *
     * @param viewer the editor viewer
     * @param offset the caret offset
     * @param resource the editor resource
     * @return the fallback contexts
     */
    protected ContentAssistContext[] createFallbackContexts(ITextViewer viewer, int offset, XtextResource resource) {
        return new ContentAssistContext[0];
    }
}
