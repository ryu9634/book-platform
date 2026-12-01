package com.ryu.ebook.outbox.repository;

import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    // 저장된 순서(ID 오름차순)대로 읽어야 같은 대상의 이벤트 순서가 뒤바뀌지 않습니다.
    List<OutboxEvent> findByStatusOrderByIdAsc(OutboxStatus status, Pageable pageable);

    long countByStatus(OutboxStatus status);

    // 엔티티를 하나씩 읽지 않고 DELETE 한 번으로 지웁니다. 지운 행 수를 돌려줍니다.
    @Transactional
    @Modifying
    @Query("delete from OutboxEvent e where e.status = :status and e.publishedAt < :before")
    int deleteByStatusAndPublishedAtBefore(@Param("status") OutboxStatus status, @Param("before") LocalDateTime before);
}
