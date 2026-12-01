package com.ryu.ebook.outbox.repository;

import com.ryu.ebook.outbox.domain.OutboxEvent;
import com.ryu.ebook.outbox.domain.OutboxStatus;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    // 저장된 순서(ID 오름차순)대로 읽어야 같은 대상의 이벤트 순서가 뒤바뀌지 않습니다.
    List<OutboxEvent> findByStatusOrderByIdAsc(OutboxStatus status, Pageable pageable);

    long countByStatus(OutboxStatus status);
}
