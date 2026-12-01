package com.ryu.ebook.order.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface OrdersRepositoryCustom {

    // 관리자 주문 조회: 상태, 주문 기간, 검색어(주문번호·회원 아이디·이름)
    Page<AdminOrderView> searchForAdmin(AdminOrderSearch search, Pageable pageable);
}
