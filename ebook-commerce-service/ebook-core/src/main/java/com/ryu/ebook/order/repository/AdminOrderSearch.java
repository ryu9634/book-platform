package com.ryu.ebook.order.repository;

import com.ryu.ebook.order.domain.OrderStatus;
import java.time.LocalDateTime;

// 관리자 주문 검색 조건. 주문 기간(from 이상, to 미만)만 필수이고 status, keyword는 null이면 조건에서 빠집니다.
public record AdminOrderSearch(OrderStatus status, LocalDateTime from, LocalDateTime to, String keyword) {
}
