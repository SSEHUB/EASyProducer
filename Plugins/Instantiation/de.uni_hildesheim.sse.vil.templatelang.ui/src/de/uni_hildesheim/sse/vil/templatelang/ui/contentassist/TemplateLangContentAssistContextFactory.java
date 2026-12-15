package de.uni_hildesheim.sse.vil.templatelang.ui.contentassist;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.xtext.Assignment;
import org.eclipse.xtext.nodemodel.ILeafNode;
import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;

import com.google.inject.Inject;

import de.uni_hildesheim.sse.vil.templatelang.services.TemplateLangGrammarAccess;
import de.uni_hildesheim.sse.vil.templatelang.templateLang.Stmt;
import de.uni_hildesheim.sse.vil.templatelang.templateLang.StmtBlock;
import net.ssehub.easy.dslCore.ui.contentAssist.AbstractStatementContentAssistContextFactory;

/**
 * Supplies VTL statement completion from the editor's runtime parse tree.
 */
public class TemplateLangContentAssistContextFactory extends AbstractStatementContentAssistContextFactory {

    @Inject
    private TemplateLangGrammarAccess grammar;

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
