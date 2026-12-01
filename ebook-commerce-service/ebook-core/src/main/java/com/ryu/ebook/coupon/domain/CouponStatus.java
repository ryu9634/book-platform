package com.ryu.ebook.coupon.domain;

// STOPPED: 관리자가 발급을 멈춘 쿠폰. 이미 받은 쿠폰은 계속 쓸 수 있습니다.
public enum CouponStatus {
    ACTIVE, STOPPED
}
