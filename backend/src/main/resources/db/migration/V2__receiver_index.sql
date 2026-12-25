-- The first index only helps lookups by sender; conversation lists also search by receiver.
CREATE INDEX IF NOT EXISTS idx_messages_receiver_time
    ON messages (receiver_id, sender_id, created_at DESC);
