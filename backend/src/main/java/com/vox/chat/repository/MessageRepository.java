package com.vox.chat.repository;

import com.vox.chat.entity.Message;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, Long> {

  @Query("""
      SELECT m FROM Message m
      WHERE (m.senderId = :me AND m.receiverId = :partner)
         OR (m.senderId = :partner AND m.receiverId = :me)
      ORDER BY m.createdAt DESC, m.id DESC""")
  Page<Message> findThread(@Param("me") String me, @Param("partner") String partner, Pageable pageable);

  /** Newest message of each conversation, one row per partner. */
  @Query(nativeQuery = true, value = """
      SELECT DISTINCT ON (t.partner) t.*
      FROM (SELECT m.*, CASE WHEN m.sender_id = :me THEN m.receiver_id ELSE m.sender_id END AS partner
            FROM messages m
            WHERE m.sender_id = :me OR m.receiver_id = :me) t
      ORDER BY t.partner, t.created_at DESC, t.id DESC""")
  List<Message> findLatestPerConversation(@Param("me") String me);

  interface UnreadCount {
    String getPartner();
    long getUnread();
  }

  @Query("""
      SELECT m.senderId AS partner, COUNT(m) AS unread FROM Message m
      WHERE m.receiverId = :me AND m.read = false
      GROUP BY m.senderId""")
  List<UnreadCount> countUnreadByPartner(@Param("me") String me);

  @Modifying
  @Query("""
      UPDATE Message m SET m.read = true
      WHERE m.senderId = :partner AND m.receiverId = :me AND m.read = false""")
  int markThreadRead(@Param("me") String me, @Param("partner") String partner);

  long countByReceiverIdAndReadFalse(String receiverId);
}
