package com.ryu.ebook.order.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.ryu.ebook.global.config.ClockConfig;
import com.ryu.ebook.global.config.JpaConfig;
import com.ryu.ebook.member.MemberFixture;
import com.ryu.ebook.member.domain.Member;
import com.ryu.ebook.member.repository.MemberRepository;
import com.ryu.ebook.order.domain.OrderStatus;
import com.ryu.ebook.order.domain.Orders;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, JpaConfig.class, ClockConfig.class})
class OrdersRepositoryTest {

    private static final LocalDateTime NOV_3 = LocalDateTime.of(2026, 11, 3, 10, 0);
    private static final LocalDateTime FROM = LocalDateTime.of(2026, 11, 1, 0, 0);
    private static final LocalDateTime TO = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final Pageable FIRST_PAGE = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "orderedAt"));

    @Autowired OrdersRepository ordersRepository;
    @Autowired MemberRepository memberRepository;

    private Member kim;
    private Member lee;

    // 11월 주문 3건(김: 결제 완료 1, 결제 대기 1 / 이: 결제 완료 1)과 10월 주문 1건(김)
    @BeforeEach
    void setUp() {
        kim = memberRepository.save(Member.create("kim01", MemberFixture.ENCODED_PASSWORD, "김독자", "kim01@example.com"));
        lee = memberRepository.save(Member.create("lee02", MemberFixture.ENCODED_PASSWORD, "이서재", "lee02@example.com"));
        Orders kimPaid = order("20261103-000001", kim, NOV_3);
        kimPaid.pay(NOV_3);
        Orders kimPending = order("20261104-000001", kim, NOV_3.plusDays(1));
        Orders leePaid = order("20261105-000001", lee, NOV_3.plusDays(2));
        leePaid.pay(NOV_3.plusDays(2));
        Orders kimOctober = order("20261003-000001", kim, NOV_3.minusMonths(1));
        ordersRepository.saveAllAndFlush(List.of(kimPaid, kimPending, leePaid, kimOctober));
    }

    @Test
    @DisplayName("상태와 검색어가 없으면 기간 안의 주문을 모두, 최근 주문부터 돌려준다")
    void searchForAdmin_조건없음_기간안의주문전체() {
        // when
        Page<AdminOrderView> page = search(null, null);

        // then
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).extracting(AdminOrderView::orderNo)
                .containsExactly("20261105-000001", "20261104-000001", "20261103-000001");
    }

    @Test
    @DisplayName("상태를 주면 그 상태의 주문만 돌려준다")
    void searchForAdmin_상태지정_해당상태만() {
        // when
        Page<AdminOrderView> page = search(OrderStatus.PENDING, null);

        // then
        assertThat(page.getContent()).extracting(AdminOrderView::orderNo).containsExactly("20261104-000001");
    }

    @Test
    @DisplayName("검색어는 주문번호는 정확히, 회원 아이디와 이름은 부분 일치로 찾는다")
    void searchForAdmin_검색어_주문번호_아이디_이름() {
        // when, then
        assertThat(search(null, "20261105-000001").getContent()).extracting(AdminOrderView::loginId)
                .containsExactly("lee02");
        assertThat(search(null, "20261105").getContent()).isEmpty();
        assertThat(search(null, "kim").getContent()).hasSize(2).allMatch(view -> view.memberId().equals(kim.getId()));
        assertThat(search(null, "서재").getContent()).extracting(AdminOrderView::memberName).containsExactly("이서재");
    }

    @Test
    @DisplayName("상태와 검색어를 함께 주면 둘 다 만족하는 주문만 돌려준다")
    void searchForAdmin_상태와검색어_모두만족() {
        // when
        Page<AdminOrderView> page = search(OrderStatus.PAID, "kim");

        // then
        assertThat(page.getContent()).extracting(AdminOrderView::orderNo).containsExactly("20261103-000001");
    }

    @Test
    @DisplayName("페이지 크기보다 주문이 많으면 전체 건수는 count 쿼리 결과를 쓴다")
    void searchForAdmin_페이징_전체건수() {
        // when
        Page<AdminOrderView> page = ordersRepository.searchForAdmin(new AdminOrderSearch(null, FROM, TO, null),
                PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "orderedAt")));

        // then
        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getTotalPages()).isEqualTo(2);
    }

    @Test
    @DisplayName("허용하지 않은 정렬 속성은 무시하고 최근 주문부터 돌려준다")
    void searchForAdmin_허용하지않은정렬_기본정렬() {
        // when
        Page<AdminOrderView> page = ordersRepository.searchForAdmin(new AdminOrderSearch(null, FROM, TO, null),
                PageRequest.of(0, 20, Sort.by("memberId")));

        // then
        assertThat(page.getContent()).extracting(AdminOrderView::orderNo)
                .containsExactly("20261105-000001", "20261104-000001", "20261103-000001");
    }

    private Page<AdminOrderView> search(OrderStatus status, String keyword) {
        return ordersRepository.searchForAdmin(new AdminOrderSearch(status, FROM, TO, keyword), FIRST_PAGE);
    }

    private Orders order(String orderNo, Member member, LocalDateTime orderedAt) {
        return Orders.create(orderNo, member.getId(), orderedAt, List.of(new Orders.Line(1L, "책", 9000)));
    }
}
