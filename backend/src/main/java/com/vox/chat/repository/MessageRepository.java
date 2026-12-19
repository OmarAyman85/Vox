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

  @Query("""
      SELECT m FROM Message m
      WHERE m.senderId = :me OR m.receiverId = :me
      ORDER BY m.createdAt DESC, m.id DESC""")
  List<Message> findAllForUserOrderByCreatedAtDesc(@Param("me") String me);

  @Modifying
  @Query("""
      UPDATE Message m SET m.read = true
      WHERE m.senderId = :partner AND m.receiverId = :me AND m.read = false""")
  int markThreadRead(@Param("me") String me, @Param("partner") String partner);

  long countByReceiverIdAndReadFalse(String receiverId);
}
