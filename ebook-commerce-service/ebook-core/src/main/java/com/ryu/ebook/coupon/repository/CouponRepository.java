package com.ryu.ebook.coupon.repository;

import com.ryu.ebook.coupon.domain.Coupon;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponRepository extends JpaRepository<Coupon, Long>, CouponRepositoryCustom {

    // 발급 직전에 쿠폰 행을 잠급니다(SELECT ... FOR UPDATE). 동시에 여러 명이 받아도 발급 수량을 넘지 않게 합니다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Coupon c where c.id = :couponId")
    Optional<Coupon> findByIdForUpdate(@Param("couponId") Long couponId);
}
