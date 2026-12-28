package com.pinecone.hydra.system.ko.kom.lookup;

import com.pinecone.framework.system.prototype.Pinenut;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.unit.imperium.ImperialTree;
import com.pinecone.hydra.unit.imperium.source.TreeMasterManipulator;

import java.util.List;

/**
 * Optional candidate index. Include early termination and alias matches as well as
 * ordinary names. The selector remains responsible for matching and DFS order.
 */
@FunctionalInterface
public interface ChildNameLookup extends Pinenut {
    enum Scope {
        BRANCH, TERMINAL
    }

    ChildNameLookup UNSUPPORTED = ( parent, name, scope ) -> null;

    /** null means unsupported; an empty list is a definitive miss. */
    List<GUID> lookupChildren( GUID parent, String name, Scope scope );

    static ChildNameLookup from( Object skeleton ) {
        if ( skeleton instanceof TreeMasterManipulator ) {
            Object source = ( (TreeMasterManipulator) skeleton ).getTrieTreeManipulator();
            if ( source instanceof ChildNameLookup ) {
                return (ChildNameLookup) source;
            }
        }
        return UNSUPPORTED;
    }

    default List<GUID> candidates( ImperialTree tree, GUID parent, String name, Scope scope ) {
        List<GUID> matches = this.lookupChildren( parent, name, scope );
        // Ambiguous names need the original child ordering (including link edges).
        if ( matches == null || matches.size() > 1 ) {
            return tree.fetchChildrenGuids( parent );
        }
        return matches;
    }
}
