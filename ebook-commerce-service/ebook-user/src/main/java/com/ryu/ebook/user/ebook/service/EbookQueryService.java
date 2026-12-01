package com.ryu.ebook.user.ebook.service;

import com.ryu.ebook.bookshelf.repository.BookshelfRepository;
import com.ryu.ebook.cart.repository.CartRepository;
import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.ebook.repository.EbookRepository;
import com.ryu.ebook.ebook.search.EbookSearchClient;
import com.ryu.ebook.ebook.search.EbookSearchCondition;
import com.ryu.ebook.ebook.search.EbookSearchProperties;
import com.ryu.ebook.ebook.search.EbookSearchResult;
import com.ryu.ebook.ebook.search.SearchUnavailableException;
import com.ryu.ebook.ebook.vector.EbookVectorClient;
import com.ryu.ebook.global.exception.BusinessException;
import com.ryu.ebook.global.exception.ErrorCode;
import com.ryu.ebook.global.metrics.ShopMetrics;
import com.ryu.ebook.user.ebook.dto.CategoryOption;
import com.ryu.ebook.user.ebook.dto.EbookDetailResponse;
import com.ryu.ebook.user.ebook.dto.EbookSort;
import com.ryu.ebook.user.ebook.dto.EbookSummaryResponse;
import com.ryu.ebook.user.ebook.dto.PurchaseState;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.PageImpl;
import java.util.function.Function;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EbookQueryService {

    // 회원에게는 숨긴 전자책을 보여 주지 않습니다. 판매 중지 도서는 보이되 구매할 수 없습니다.
    private static final Set<EbookStatus> VISIBLE = EnumSet.of(EbookStatus.ON_SALE, EbookStatus.STOP_SALE);

    // 모델에 한 번에 넘길 후보 수 상한. 넘기는 책이 많아질수록 입력 토큰이 그만큼 늘어납니다.
    private static final int RECOMMENDATION_MAX_SIZE = 20;

    private final EbookRepository ebookRepository;
    private final CategoryCacheService categoryCacheService;
    private final BookshelfRepository bookshelfRepository;
    private final CartRepository cartRepository;
    private final EbookSearchClient ebookSearchClient;
    private final EbookSearchProperties searchProperties;
    private final EbookVectorClient ebookVectorClient;
    private final ShopMetrics metrics;

    /**
     * 전자책 목록과 검색.
     * 검색어가 있으면 검색 엔진(Elasticsearch)이 일치하는 전자책의 ID를 찾고, 내용은 DB에서 읽습니다.
     * 가격과 판매 상태는 DB가 기준이라, 색인이 조금 늦어도 화면에 틀린 값이 나오지 않습니다.
     * 검색 엔진을 쓸 수 없으면 DB의 LIKE 검색으로 넘어갑니다(검색 품질은 떨어지지만 화면은 뜹니다).
     */
    public Page<EbookSummaryResponse> search(String keyword, Long categoryId, EbookSort sort, Pageable pageable) {
        String normalized = keyword == null || keyword.isBlank() ? null : keyword.trim();
        EbookSort effectiveSort = EbookSort.orDefault(sort, normalized);
        Map<Long, String> categoryNames = categoryNames();
        return findPage(normalized, categoryId, effectiveSort, pageable)
                .map(ebook -> EbookSummaryResponse.of(ebook, categoryNames.get(ebook.getCategoryId())));
    }

    private Page<Ebook> findPage(String keyword, Long categoryId, EbookSort sort, Pageable pageable) {
        if (keyword != null) {
            try {
                return searchWithEngine(keyword, categoryId, sort, pageable);
            } catch (SearchUnavailableException e) {
                metrics.searchFallback("keyword");
                log.warn("search engine unavailable. fallback to database. cause={}", e.getMessage());
            }
        }
        // DB 검색에는 관련도가 없어 관련도순 요청은 인기순으로 대신합니다.
        Sort dbSort = (sort == EbookSort.RELEVANCE ? EbookSort.POPULAR : sort).sort();
        return ebookRepository.search(VISIBLE, keyword, categoryId,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), dbSort));
    }

    private Page<Ebook> searchWithEngine(String keyword, Long categoryId, EbookSort sort, Pageable pageable) {
        EbookSearchCondition condition = new EbookSearchCondition(keyword, categoryId, VISIBLE, false, true);
        if (sort == EbookSort.RELEVANCE) {
            // 관련도순: 페이지 나누기도 검색 엔진이 합니다. 그 페이지의 ID만 DB에서 읽어 같은 순서로 놓습니다.
            EbookSearchResult result = ebookSearchClient.search(condition, (int) pageable.getOffset(), pageable.getPageSize());
            return new PageImpl<>(loadInOrder(result.ebookIds(), VISIBLE), pageable, result.totalHits());
        }
        // 인기순, 가격순 등: 검색 엔진에서는 일치하는 ID만 받고 정렬과 페이지 나누기는 DB가 합니다.
        // 판매 수와 가격은 주문·환불 때마다 바뀌어, 색인에 두면 그때마다 다시 색인해야 하기 때문입니다.
        EbookSearchResult result = ebookSearchClient.search(condition, 0, searchProperties.maxMatches());
        if (result.ebookIds().isEmpty()) {
            return Page.empty(pageable);
        }
        return ebookRepository.findByIdInAndStatusIn(result.ebookIds(), VISIBLE,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.sort()));
    }

    // 검색 엔진이 준 순서를 유지합니다. 색인에는 있지만 그 사이 숨겨졌거나 지워진 책은 빠집니다.
    private List<Ebook> loadInOrder(List<Long> ids, Set<EbookStatus> statuses) {
        Map<Long, Ebook> byId = ebookRepository.findAllById(ids).stream()
                .filter(ebook -> statuses.contains(ebook.getStatus()))
                .collect(Collectors.toMap(Ebook::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    // 챗봇 추천 후보. 회원이 바로 살 수 있어야 의미가 있으므로 판매 중인 책만 고릅니다.
    // 목록 화면과 달리 소개 글까지 검색하고, 모델에 넘길 개수를 상한으로 묶습니다.
    // 키워드 검색에서는 낱말이 하나만 맞아도 후보로 올립니다(많이 맞을수록 위). 모델이 "번아웃 위로 에세이"처럼
    // 여러 낱말을 한꺼번에 넘기는데, 전부 들어 있는 책만 찾으면 후보가 거의 나오지 않기 때문입니다.
    public List<EbookSummaryResponse> searchForRecommendation(String keyword, Long categoryId, int size) {
        String normalized = keyword == null || keyword.isBlank() ? null : keyword.trim();
        int limited = Math.min(Math.max(size, 1), RECOMMENDATION_MAX_SIZE);
        Set<EbookStatus> onSale = EnumSet.of(EbookStatus.ON_SALE);
        Map<Long, String> categoryNames = categoryNames();
        return findRecommendationCandidates(normalized, categoryId, limited, onSale).stream()
                .map(ebook -> EbookSummaryResponse.of(ebook, categoryNames.get(ebook.getCategoryId())))
                .toList();
    }

    /**
     * 추천 후보는 두 가지 검색을 합칩니다(하이브리드 검색).
     * - 키워드 검색(Elasticsearch): 제목, 저자처럼 낱말이 그대로 맞는 책을 정확히 찾습니다.
     * - 의미 검색(pgvector): "퇴사하고 싶을 때 읽을 책"처럼 낱말이 겹치지 않아도 소개 글의 뜻이 가까운 책을 찾습니다.
     * 두 결과를 번갈아 놓아 한쪽에 치우치지 않게 하고, 내용은 DB에서 읽습니다.
     * 둘 중 하나가 죽어도 남은 쪽으로 답하고, 둘 다 쓸 수 없으면 DB의 LIKE 검색으로 넘어갑니다.
     */
    private List<Ebook> findRecommendationCandidates(String keyword, Long categoryId, int size, Set<EbookStatus> statuses) {
        if (keyword != null) {
            List<Long> byKeyword = searchByKeyword(keyword, categoryId, size, statuses);
            List<Long> byMeaning = searchByMeaning(keyword, categoryId, size, statuses);
            if (byKeyword != null || byMeaning != null) {
                List<Long> merged = interleave(byKeyword == null ? List.of() : byKeyword,
                        byMeaning == null ? List.of() : byMeaning, size);
                return loadInOrder(merged, statuses);
            }
        }
        return ebookRepository
                .searchIncludingDescription(statuses, keyword, categoryId, PageRequest.of(0, size, EbookSort.POPULAR.sort()))
                .getContent();
    }

    // 쓸 수 없으면 null(결과 없음인 빈 목록과 구분합니다).
    private List<Long> searchByKeyword(String keyword, Long categoryId, int size, Set<EbookStatus> statuses) {
        try {
            EbookSearchCondition condition = new EbookSearchCondition(keyword, categoryId, statuses, true, false);
            return ebookSearchClient.search(condition, 0, size).ebookIds();
        } catch (SearchUnavailableException e) {
            metrics.searchFallback("keyword");
            log.warn("search engine unavailable. cause={}", e.getMessage());
            return null;
        }
    }

    // 벡터 저장소에는 분류를 넣지 않았습니다. 분류로 좁힌 검색은 뜻이 가까운 책을 넉넉히 받아 DB의 분류로 거릅니다.
    private List<Long> searchByMeaning(String query, Long categoryId, int size, Set<EbookStatus> statuses) {
        try {
            List<Long> ids = ebookVectorClient.searchSimilar(query, statuses, categoryId == null ? size : size * 3);
            if (categoryId == null || ids.isEmpty()) {
                return ids;
            }
            Set<Long> inCategory = ebookRepository.findAllById(ids).stream()
                    .filter(ebook -> categoryId.equals(ebook.getCategoryId()))
                    .map(Ebook::getId).collect(Collectors.toSet());
            return ids.stream().filter(inCategory::contains).limit(size).toList();
        } catch (SearchUnavailableException e) {
            metrics.searchFallback("vector");
            log.warn("vector search unavailable. cause={}", e.getMessage());
            return null;
        }
    }

    // 두 목록을 한 개씩 번갈아 놓습니다. 양쪽에 다 있는 책은 먼저 나온 자리에 한 번만 둡니다.
    static List<Long> interleave(List<Long> first, List<Long> second, int limit) {
        LinkedHashSet<Long> merged = new LinkedHashSet<>();
        for (int i = 0; i < Math.max(first.size(), second.size()) && merged.size() < limit; i++) {
            if (i < first.size()) {
                merged.add(first.get(i));
            }
            if (i < second.size() && merged.size() < limit) {
                merged.add(second.get(i));
            }
        }
        return List.copyOf(merged);
    }

    // 챗봇이 추천한 책을 ID로 다시 읽습니다. 그 사이 숨김으로 바뀐 책은 보여 주지 않습니다.
    public Map<Long, EbookSummaryResponse> summariesById(Collection<Long> ebookIds) {
        if (ebookIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> categoryNames = categoryNames();
        return ebookRepository.findAllById(ebookIds).stream()
                .filter(ebook -> !ebook.isHidden())
                .collect(Collectors.toMap(Ebook::getId,
                        ebook -> EbookSummaryResponse.of(ebook, categoryNames.get(ebook.getCategoryId())),
                        (a, b) -> a));
    }

    public List<EbookSummaryResponse> bestsellers() {
        return toSummaries(ebookRepository.findTop8ByStatusOrderBySalesCountDescIdDesc(EbookStatus.ON_SALE));
    }

    public List<EbookSummaryResponse> newArrivals() {
        return toSummaries(ebookRepository.findTop8ByStatusOrderByIdDesc(EbookStatus.ON_SALE));
    }

    // 숨긴 전자책은 없는 것과 똑같이 404로 답합니다.
    public EbookDetailResponse getEbook(Long ebookId) {
        Ebook ebook = ebookRepository.findById(ebookId)
                .filter(e -> !e.isHidden())
                .orElseThrow(() -> new BusinessException(ErrorCode.EBOOK_NOT_FOUND));
        return EbookDetailResponse.of(ebook, categoryNames().get(ebook.getCategoryId()));
    }

    public PurchaseState purchaseState(Long memberId, Long ebookId) {
        if (bookshelfRepository.existsByMemberIdAndEbookIdAndActiveTrue(memberId, ebookId)) {
            return PurchaseState.OWNED;
        }
        boolean inCart = cartRepository.findByMemberId(memberId).map(cart -> cart.contains(ebookId)).orElse(false);
        return inCart ? PurchaseState.IN_CART : PurchaseState.CAN_PURCHASE;
    }

    public List<CategoryOption> categoryOptions() {
        return categoryCacheService.options();
    }

    private List<EbookSummaryResponse> toSummaries(List<Ebook> ebooks) {
        Map<Long, String> categoryNames = categoryNames();
        return ebooks.stream().map(e -> EbookSummaryResponse.of(e, categoryNames.get(e.getCategoryId()))).toList();
    }

    private Map<Long, String> categoryNames() {
        return categoryCacheService.options().stream()
                .collect(Collectors.toMap(CategoryOption::id, CategoryOption::name, (a, b) -> a));
    }
}
