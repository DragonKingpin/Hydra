package com.pinecone.hydra.file.ibatis;

import com.pinecone.framework.util.id.GUID;
import com.pinecone.hydra.storage.file.entity.ElementNode;
import com.pinecone.hydra.storage.file.entity.FileNode;
import com.pinecone.hydra.storage.file.entity.GenericFileNode;
import com.pinecone.hydra.storage.file.source.FileManipulator;
import com.pinecone.slime.jelly.source.ibatis.IbatisDataAccessObject;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
@IbatisDataAccessObject
public interface FileMapper extends FileManipulator {
    FileNode getFileNode(GUID guid, ElementNode element);
    void insert( FileNode fileNode );

    @Override
    @Select("SELECT id FROM hydra_uofs_folders WHERE guid=#{guid} FOR UPDATE")
    Long lockParent( @Param("guid") GUID guid );

    @Override
    @Insert("INSERT INTO hydra_uofs_nodes (guid,bucket_guid,type) VALUES (#{guid},#{bucket},#{type})")
    void insertDetachedNode( @Param("guid") GUID guid, @Param("bucket") GUID bucket, @Param("type") String type );

    @Override
    @Insert("INSERT INTO hydra_uofs_node_tree (guid,bucket_guid,parent_guid,linked_type) "
            + "SELECT f.guid,f.bucket_guid,p.guid,'Owned' FROM hydra_uofs_files f "
            + "JOIN hydra_uofs_folders p ON p.guid=#{parent} AND p.bucket_guid=f.bucket_guid "
            + "WHERE f.guid=#{guid} AND f.bucket_guid=#{bucket} AND BINARY f.name=CONCAT('.uofs-stage-',f.guid) "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_files candidate "
            + "JOIN hydra_uofs_node_tree edge ON edge.guid=candidate.guid "
            + "WHERE candidate.name=#{name} AND edge.parent_guid=p.guid) "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_folders candidate "
            + "JOIN hydra_uofs_node_tree edge ON edge.guid=candidate.guid "
            + "WHERE candidate.name=#{name} AND edge.parent_guid=p.guid) "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_symbolic candidate "
            + "JOIN hydra_uofs_node_tree edge ON edge.guid=candidate.guid "
            + "WHERE candidate.name=#{name} AND edge.parent_guid=p.guid) "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_node_tree edge "
            + "WHERE edge.parent_guid=p.guid AND edge.tag_name=#{name} "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_files child WHERE child.guid=edge.guid) "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_folders child WHERE child.guid=edge.guid) "
            + "AND NOT EXISTS (SELECT 1 FROM hydra_uofs_symbolic child WHERE child.guid=edge.guid))")
    int publishNewFile( @Param("guid") GUID guid, @Param("parent") GUID parent,
                        @Param("bucket") GUID bucket, @Param("name") String name );

    // One InnoDB statement switches the owned edge and retires the previous allocation.
    // Never replace an alias or a node with a second owner.
    @Override
    @Update("UPDATE hydra_uofs_node_tree t JOIN hydra_uofs_files a ON a.guid=t.guid AND a.bucket_guid=t.bucket_guid "
            + "JOIN hydra_uofs_files b ON b.guid=#{guid} AND b.bucket_guid=t.bucket_guid "
            + "LEFT JOIN hydra_uofs_node_tree h ON h.guid=t.guid AND h.id!=t.id "
            + "SET t.guid=b.guid, a.name=CONCAT('.uofs-stage-',a.guid), b.name=#{name}, b.update_time=NOW() "
            + "WHERE t.guid=#{previous} AND t.parent_guid=#{parent} AND t.bucket_guid=#{bucket} "
            + "AND t.linked_type='Owned' AND h.id IS NULL AND BINARY a.name=#{name} "
            + "AND a.definition_size=#{length} AND a.checksum=#{checksum} AND a.crc32_xor=#{crc32} "
            + "AND b.name=CONCAT('.uofs-stage-',b.guid)")
    int replaceFile( @Param("guid") GUID guid, @Param("parent") GUID parent, @Param("bucket") GUID bucket,
                     @Param("name") String name, @Param("previous") GUID previous, @Param("length") long length,
                     @Param("checksum") long checksum, @Param("crc32") long crc32 );

    @Override
    @Select("SELECT COUNT(*) FROM hydra_uofs_files f LEFT JOIN hydra_uofs_node_tree t ON f.guid=t.guid "
            + "WHERE f.guid=#{guid} AND f.bucket_guid=#{bucket} AND t.id IS NULL")
    boolean isDetached( @Param("guid") GUID guid, @Param("bucket") GUID bucket );

    @Override
    @Select("SELECT f.guid FROM hydra_uofs_files f LEFT JOIN hydra_uofs_node_tree t ON f.guid=t.guid "
            + "JOIN hydra_uofs_file_reclaim_intent intent ON intent.file_guid=f.guid AND intent.bucket_guid=f.bucket_guid "
            + "WHERE f.bucket_guid=#{bucket} AND t.id IS NULL AND f.name=CONCAT(#{prefix},f.guid) "
            + "AND intent.reason='STAGING' AND intent.status='PENDING' AND intent.next_retry_time<=NOW() "
            + "AND f.update_time < DATE_SUB(NOW(), INTERVAL 1 DAY) LIMIT 64")
    List<GUID> abandonedFiles( @Param("bucket") GUID bucket, @Param("prefix") String prefix );
    void remove( GUID guid );
    GenericFileNode getFileNodeByGuid(GUID guid);

    List<GUID > getGuidsByName(String name );

    List<GUID > getGuidsByNameID(@Param("name") String name, @Param("guid") GUID guid );

    List<GUID > dumpGuid();

    @Override
    long countByBucketGuid( @Param("bucketGuid") GUID bucketGuid );

    @Override
    List<GUID> listGuidsByBucketGuid(
            @Param("bucketGuid") GUID bucketGuid,
            @Param("lastGuid") GUID lastGuid,
            @Param("limit") int limit
    );

    @Override
    void deleteByBucketGuid( @Param("bucketGuid") GUID bucketGuid );

    void update( FileNode fileNode );

    void rename( @Param("guid") GUID guid, @Param("newName") String newName );
}
