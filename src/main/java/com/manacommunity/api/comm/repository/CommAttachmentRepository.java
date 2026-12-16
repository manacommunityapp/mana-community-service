package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommAttachment;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CommAttachmentRepository extends JpaRepository<CommAttachment, UUID> {

    List<CommAttachment> findByMessageId(UUID messageId);

    List<CommAttachment> findByMessageIdIn(List<UUID> messageIds);

    @Query("""
            SELECT a FROM CommAttachment a
            WHERE a.conversationId IN :conversationIds
              AND (LOWER(a.mimeType) LIKE 'image/%' OR LOWER(a.mimeType) LIKE 'video/%')
            ORDER BY a.createdAt DESC
            """)
    List<CommAttachment> findMediaGallery(
            @Param("conversationIds") List<UUID> conversationIds,
            Pageable pageable);

    @Query("""
            SELECT a FROM CommAttachment a
            WHERE a.conversationId IN :conversationIds
              AND LOWER(a.mimeType) NOT LIKE 'image/%'
              AND LOWER(a.mimeType) NOT LIKE 'video/%'
            ORDER BY a.createdAt DESC
            """)
    List<CommAttachment> findSharedDocuments(
            @Param("conversationIds") List<UUID> conversationIds,
            Pageable pageable);
}
