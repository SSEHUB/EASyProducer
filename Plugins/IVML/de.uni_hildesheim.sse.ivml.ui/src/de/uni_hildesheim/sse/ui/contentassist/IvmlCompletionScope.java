package de.uni_hildesheim.sse.ui.contentassist;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.xtext.EcoreUtil2;
import org.eclipse.xtext.nodemodel.INode;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;

import de.uni_hildesheim.sse.ivml.ActualArgument;
import de.uni_hildesheim.sse.ivml.AttrAssignment;
import de.uni_hildesheim.sse.ivml.ContainerOp;
import de.uni_hildesheim.sse.ivml.Declaration;
import de.uni_hildesheim.sse.ivml.ExpressionAccess;
import de.uni_hildesheim.sse.ivml.LetExpression;
import de.uni_hildesheim.sse.ivml.OpDefParameter;
import de.uni_hildesheim.sse.ivml.OpDefStatement;
import de.uni_hildesheim.sse.ivml.PrimaryExpression;
import de.uni_hildesheim.sse.ivml.Project;
import de.uni_hildesheim.sse.ivml.Type;
import de.uni_hildesheim.sse.ivml.Typedef;
import de.uni_hildesheim.sse.ivml.TypedefCompound;
import de.uni_hildesheim.sse.ivml.Value;
import de.uni_hildesheim.sse.ivml.VariableDeclaration;
import de.uni_hildesheim.sse.ivml.VariableDeclarationPart;
import de.uni_hildesheim.sse.translation.Utils;

/** Resolves names in the unsaved IVML document, starting from the innermost scope. */
final class IvmlCompletionScope {

    private final Project project;

    /**
     * Selects the project containing the current expression.
     *
     * @param context the expression's semantic context
     */
    IvmlCompletionScope(EObject context) {
        project = EcoreUtil2.getContainerOfType(context, Project.class);
    }

    /**
     * Returns the variables visible in the editor's runtime parse tree.
     *
     * @param context the expression's semantic context
     * @param previous the token before the proposal
     * @return the visible names and their declared types
     */
    Map<String, Type> visibleVariables(EObject context, INode previous) {
        Map<String, Type> variables = new LinkedHashMap<>();
        EObject child = null;
        for (EObject current = context; current != null; current = current.eContainer()) {
            if (current instanceof LetExpression let) {
                if (isBound(child, let.getSubExpr(), previous, "in")) {
                    addVariable(variables, let.getName(), let.getType());
                }
            } else if (current instanceof ContainerOp operation) {
                addIterators(variables, operation, child, previous);
            } else if (current instanceof OpDefStatement operation) {
                addParameters(variables, operation, child, previous);
            } else if (current instanceof TypedefCompound compound) {
                addCompoundMembers(variables, compound, new HashSet<>());
            } else if (current instanceof AttrAssignment assignment) {
                addDeclarations(variables, assignment.getElements(), false);
            } else if (current instanceof Project currentProject && currentProject.getContents() != null) {
                addDeclarations(variables, currentProject.getContents().getElements(), true);
            }
            child = current;
        }
        return variables;
    }

    /**
     * Checks whether a binding is visible in its body, including a body that has just been started.
     *
     * @param child the child on the path from the caret to the binding
     * @param body the parsed binding body
     * @param previous the token before the proposal
     * @param delimiter the token that introduces the body
     * @return whether the caret is in the body
     */
    private static boolean isBound(EObject child, EObject body, INode previous, String delimiter) {
        return child == null ? delimiter.equals(previous.getText()) : child == body;
    }

    /**
     * Adds the named parameters of an operation.
     *
     * @param variables the names already collected
     * @param operation the enclosing operation
     * @param child the child on the path from the caret
     * @param previous the token before the proposal
     */
    private static void addParameters(Map<String, Type> variables, OpDefStatement operation, EObject child,
        INode previous) {
        if (operation.getParam() != null) {
            for (OpDefParameter parameter : operation.getParam().getList()) {
                INode node = NodeModelUtils.getNode(parameter);
                if (child != operation.getParam() || (node != null && node.getEndOffset() <= previous.getEndOffset())) {
                    addVariable(variables, parameter.getId(), parameter.getType());
                }
            }
        }
    }

    /**
     * Adds iterator declarations inside a container operation's predicate or body.
     *
     * @param variables the names already collected
     * @param operation the enclosing container operation
     * @param child the child on the path from the caret
     * @param previous the token before the proposal
     */
    private static void addIterators(Map<String, Type> variables, ContainerOp operation, EObject child,
        INode previous) {
        if (operation.getDecl() != null && (child instanceof ActualArgument || "|".equals(previous.getText()))) {
            for (Declaration declaration : operation.getDecl().getDecl()) {
                for (String name : declaration.getId()) {
                    addVariable(variables, name, declaration.getType());
                }
            }
        }
    }

    /**
     * Finds the compound type of a member access receiver.
     *
     * @param access the member access at the caret
     * @param variables the visible variable types
     * @return the receiver compound, if declared in the current project
     */
    TypedefCompound receiverCompound(ExpressionAccess access, Map<String, Type> variables) {
        if (access.eContainer() instanceof PrimaryExpression primary && primary.getLit() != null) {
            Value value = primary.getLit().getVal();
            if (value != null && value.getSelf() != null) {
                return EcoreUtil2.getContainerOfType(access, TypedefCompound.class);
            }
        }
        return findCompound(receiverType(access, variables));
    }

    /**
     * Resolves the declared type to the left of a field access or operation.
     *
     * @param access the field access or operation at the caret
     * @param variables the visible variable types
     * @return the declared type, if it can be resolved
     */
    Type receiverType(EObject access, Map<String, Type> variables) {
        if (access.eContainer() instanceof ExpressionAccess parent) {
            TypedefCompound receiver = receiverCompound(parent, variables);
            return members(receiver).get(parent.getName());
        }
        if (access.eContainer() instanceof PrimaryExpression primary && primary.getLit() != null) {
            Value value = primary.getLit().getVal();
            if (value != null && value.getQValue() != null) {
                return variables.get(Utils.getQualifiedNameString(value.getQValue()));
            }
        }
        return null;
    }

    /**
     * Returns a compound's visible fields, including fields inherited from local compounds.
     *
     * @param compound the receiver compound, if available
     * @return the field names and types
     */
    Map<String, Type> members(TypedefCompound compound) {
        Map<String, Type> result = new LinkedHashMap<>();
        addCompoundMembers(result, compound, new HashSet<>());
        return result;
    }

    /**
     * Collects fields, visiting each compound at most once in an incomplete or cyclic model.
     *
     * @param variables the names already collected
     * @param compound the compound to visit
     * @param visited the compounds already visited
     */
    private void addCompoundMembers(Map<String, Type> variables, TypedefCompound compound,
        Set<TypedefCompound> visited) {
        if (compound != null && visited.add(compound)) {
            addDeclarations(variables, compound.getElements(), true);
            for (String parent : compound.getSuper()) {
                addCompoundMembers(variables, findCompound(parent), visited);
            }
        }
    }

    /**
     * Adds variables declared directly or inside attribute assignments.
     *
     * @param variables the names already collected
     * @param elements the elements in the current scope
     * @param includeAssignments whether to include declarations contributed by attribute assignments
     */
    private static void addDeclarations(Map<String, Type> variables, List<EObject> elements,
        boolean includeAssignments) {
        for (EObject element : elements) {
            if (element instanceof VariableDeclaration declaration) {
                for (VariableDeclarationPart part : declaration.getDecls()) {
                    addVariable(variables, part.getName(), declaration.getType());
                }
            } else if (includeAssignments && element instanceof AttrAssignment assignment) {
                addDeclarations(variables, assignment.getElements(), true);
            }
        }
    }

    /**
     * Adds a name unless it has already been resolved in a closer scope.
     *
     * @param variables the names already collected
     * @param name the new name
     * @param type its declared type, if known
     */
    private static void addVariable(Map<String, Type> variables, String name, Type type) {
        if (name != null && !variables.containsKey(name)) {
            variables.put(name, type);
        }
    }

    /**
     * Finds the local compound referenced by a named or reference type.
     *
     * @param type the declared variable type
     * @return the local compound, if any
     */
    private TypedefCompound findCompound(Type type) {
        while (type != null && type.getDerived() != null && "refTo".equals(type.getDerived().getOp())) {
            type = type.getDerived().getType();
        }
        return type == null || type.getId() == null ? null : findCompound(Utils.getQualifiedNameString(type.getId()));
    }

    /**
     * Looks up a compound name in the active project.
     *
     * @param name the name to resolve
     * @return the local compound, if any
     */
    private TypedefCompound findCompound(String name) {
        if (project != null && project.getContents() != null) {
            for (EObject element : project.getContents().getElements()) {
                if (element instanceof Typedef definition && definition.getTCompound() != null) {
                    TypedefCompound compound = definition.getTCompound();
                    if (name.equals(compound.getName()) || name.equals(project.getName() + "::" + compound.getName())) {
                        return compound;
                    }
                }
            }
        }
        return null;
    }
}
