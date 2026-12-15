package de.uni_hildesheim.sse.vil.templatelang.ui.contentassist;

import java.io.StringReader;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.Region;
import org.eclipse.swt.graphics.Point;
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

import de.uni_hildesheim.sse.vil.templatelang.services.TemplateLangGrammarAccess;
import de.uni_hildesheim.sse.vil.templatelang.templateLang.Stmt;
import de.uni_hildesheim.sse.vil.templatelang.templateLang.StmtBlock;

/**
 * Supplies VTL statement completion from the editor's runtime parse tree.
 */
public class TemplateLangContentAssistContextFactory implements ContentAssistContext.Factory {

    @Inject
    private Provider<ContentAssistContext.Builder> builders;

    @Inject
    private PrefixMatcher matcher;

    @Inject
    private TemplateLangGrammarAccess grammar;

    @Override
    public ContentAssistContext[] create(ITextViewer viewer, int offset, XtextResource resource) {
        IParseResult parse = resource.getParseResult();
        if (parse == null || offset <= 0) {
            return new ContentAssistContext[0];
        }
        String text = parse.getRootNode().getText();
        if (offset > text.length()) {
            return new ContentAssistContext[0];
        }
        int start = identifierStart(text, offset);
        ContentAssistContext context = createStatementContext(viewer, resource, offset, start, text, parse);
        if (context == null && start < offset && parse.hasSyntaxErrors()) {
            // An unfinished identifier can make the runtime parser recover outside the inner block.
            String withoutPrefix = text.substring(0, start) + " ".repeat(offset - start) + text.substring(offset);
            IParseResult recovered = resource.getParser().parse(new StringReader(withoutPrefix));
            context = createStatementContext(viewer, resource, offset, start, text, recovered);
        }
        return context == null ? new ContentAssistContext[0] : new ContentAssistContext[] {context};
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
        StmtBlock block = enclosingBlock(previous, start);
        if (block == null) {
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
            .setCurrentModel(block).setPreviousModel(block).setMatcher(matcher)
            .setPrefix(text.substring(start, offset))
            .setReplaceRegion(new Region(start, offset - start + selectedLength))
            .setSelectedText(text.substring(offset, offset + selectedLength));
        context.accept(grammar.getStmtBlockAccess().getStmtsAssignment_2());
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
     * Finds the statement block that can accept another statement at this position.
     *
     * @param previous the preceding token
     * @param offset the position before the prefix
     * @return the innermost eligible block
     */
    private static StmtBlock enclosingBlock(ILeafNode previous, int offset) {
        if (previous == null || previous.getEndOffset() > offset) {
            return null;
        }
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
