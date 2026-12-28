package com.pinecone.hydra.storage.file.external;

import com.pinecone.hydra.system.ko.kom.lookup.ChildNameLookup;
import com.pinecone.framework.util.id.GUID;
import com.pinecone.framework.util.name.path.PathResolver;
import com.pinecone.hydra.storage.file.source.ExternalSymbolicManipulator;
import com.pinecone.hydra.system.ko.dao.GUIDNameManipulator;
import com.pinecone.hydra.system.ko.kom.MultiFolderPathSelector;
import com.pinecone.hydra.system.ko.kom.ReparseLinkSelector;
import com.pinecone.hydra.unit.imperium.ImperialTree;
import com.pinecone.hydra.unit.imperium.entity.ReparseLinkNode;

import java.util.List;

public class TitanExternalSymbolicSelector extends ReparseLinkSelector implements ExternalSymbolicSelector {
    protected ExternalSymbolicManipulator mExternalSymbolicManipulator;

    public TitanExternalSymbolicSelector( PathResolver resolver, ImperialTree tree, GUIDNameManipulator dir,
            GUIDNameManipulator[] files, ExternalSymbolicManipulator symbolic, ChildNameLookup lookup ) {
        super( resolver, tree, new GUIDNameManipulator[]{ dir }, files, lookup );
        this.mExternalSymbolicManipulator = symbolic;
    }

    public TitanExternalSymbolicSelector( MultiFolderPathSelector pathSelector ) {
        super( pathSelector );
    }

    public TitanExternalSymbolicSelector(
            PathResolver pathResolver, ImperialTree trieTree, GUIDNameManipulator dirMan, GUIDNameManipulator[] fileMans,
            ExternalSymbolicManipulator externalSymbolicManipulator
    ) {
        super( pathResolver, trieTree, new GUIDNameManipulator[]{ dirMan }, fileMans );
        this.mExternalSymbolicManipulator = externalSymbolicManipulator;
    }

    public TitanExternalSymbolicSelector(
            PathResolver pathResolver, ImperialTree trieTree, GUIDNameManipulator[] dirMans, GUIDNameManipulator[] fileMans,
            ExternalSymbolicManipulator externalSymbolicManipulator
    ) {
        super( pathResolver, trieTree, dirMans, fileMans );
        this.mExternalSymbolicManipulator = externalSymbolicManipulator;
    }

    @Override
    public Object search( String[] parts ) {
        List<String> resolvedParts = this.pathResolver.resolvePath(parts);
        return this.dfsSearch( resolvedParts );
    }

    @Override
    public ReparseLinkNode searchLinkNode(String[] parts ) {
        Object result = this.search( parts );
        if( result instanceof ReparseLinkNode ) {
            return (ReparseLinkNode) result;
        }
        return null;
    }

    @Override
    protected Object beforeDFSTermination( String currentPart, GUID guid ) {
        Object obj = super.beforeDFSTermination( currentPart, guid );
        if ( obj == null ) {
            boolean b = this.mExternalSymbolicManipulator.isSymbolicMatchedByNameGuid( currentPart, guid );
            if ( b ) {
                return guid;
            }
        }

        return guid;
    }

    @Override
    protected Object tryTerminationBlock( String currentPart, GUID guid ) {
        Object obj = super.tryTerminationBlock( currentPart, guid );
        if ( obj == null ) {
            boolean b = this.mExternalSymbolicManipulator.isSymbolicMatchedByNameGuid( currentPart, guid );
            if ( b ) {
                return guid;
            }
        }

        return obj;
    }
}
