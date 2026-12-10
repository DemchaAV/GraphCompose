package com.demcha.compose.document.layout;

import com.demcha.compose.document.node.DocumentNode;

import java.util.List;

/**
 * The children of a composite that are made when it is prepared rather than
 * read from its node.
 *
 * <p>A composite's children are normally its node's
 * ({@link NodeDefinition#children}). A list whose items hold blocks is laid out
 * as a column of pieces whose geometry — where a block starts, past a measured
 * marker — is known only once the list is measured, so the pieces are made in
 * {@code prepare} and carried here; the compiler reads them in place of the
 * node's ({@link LayoutCompiler}). They belong to one prepared node, so the
 * compiler prepares the same piece objects it measured.</p>
 *
 * @param children the composite's children, in order
 * @author Artem Demchyshyn
 */
record PreparedChildren(List<DocumentNode> children) implements PreparedNodeLayout {

    PreparedChildren {
        children = List.copyOf(children);
    }

    /**
     * The children of a prepared composite: those it was prepared with, where it
     * carries them, otherwise its definition's children of the node being placed —
     * which is not always the prepared node: a definition's prepare may return a
     * copy, and the node's own children are the ones placed.
     *
     * @param node       the node being placed
     * @param prepared   its prepared composite
     * @param definition its definition
     * @return the children to lay out
     */
    static List<DocumentNode> of(DocumentNode node,
                                 PreparedNode<DocumentNode> prepared,
                                 NodeDefinition<DocumentNode> definition) {
        return prepared.preparedLayout() instanceof PreparedChildren carried
                ? carried.children()
                : definition.children(node);
    }
}
