package com.ryu.ebook.ebook.vector;

import static org.assertj.core.api.Assertions.assertThat;

import com.ryu.ebook.ebook.domain.Ebook;
import com.ryu.ebook.ebook.domain.EbookStatus;
import com.ryu.ebook.support.KeywordEmbeddingModel;
import com.ryu.ebook.support.PgvectorTestcontainersConfiguration;
import com.ryu.ebook.support.TestcontainersConfiguration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 실제 PostgreSQL + pgvector에 전자책 임베딩을 저장하고 가까운 벡터를 찾습니다.
 * 임베딩 모델만 결과가 고정된 대역(KeywordEmbeddingModel)으로 바꿉니다. 저장, 덮어쓰기, 상태 필터, 유사도 기준, 삭제를 확인합니다.
 */
@Import({TestcontainersConfiguration.class, PgvectorTestcontainersConfiguration.class,
        PgVectorEbookVectorClientTest.EmbeddingConfig.class})
@SpringBootTest(properties = {"ebook.vector.enabled=true", "ebook.vector.similarity-threshold=0.2"})
class PgVectorEbookVectorClientTest {

    private static final Set<EbookStatus> ON_SALE = EnumSet.of(EbookStatus.ON_SALE);

    @Autowired EbookVectorClient vectorClient;

    @TestConfiguration(proxyBeanMethods = false)
    static class EmbeddingConfig {

        // 설정의 차원(1024)과 같은 길이의 벡터를 냅니다.
        @Bean
        EmbeddingModel keywordEmbeddingModel() {
            return new KeywordEmbeddingModel(1024);
        }
    }

    // 매 테스트를 빈 저장소에서 시작합니다.
    @BeforeEach
    void setUp() {
        vectorClient.deleteAll();
        Ebook hidden = ebook(3L, "숨겨 둔 휴식 안내서", "김숨김", "번아웃 직장인 휴식 회복 안내");
        hidden.changeStatus(EbookStatus.HIDDEN);
        vectorClient.index(List.of(
                ebook(1L, "쉬어도 괜찮아", "이위로", "번아웃 직장인 에게 건네는 휴식 과 회복 이야기"),
                ebook(2L, "자바의 정석", "남궁성", "자바 문법 과 객체지향 프로그래밍 입문"),
                hidden));
    }

    @Test
    @DisplayName("질문과 가까운 책을 가까운 순으로 찾고, 관계없는 책은 유사도 기준에 걸려 빠진다")
    void searchSimilar_가까운순() {
        // when, then
        assertThat(vectorClient.searchSimilar("번아웃 직장인 휴식", ON_SALE, 5)).containsExactly(1L);
        assertThat(vectorClient.searchSimilar("자바 프로그래밍 입문", ON_SALE, 5)).containsExactly(2L);
        assertThat(vectorClient.searchSimilar("요리 레시피", ON_SALE, 5)).isEmpty();
    }

    @Test
    @DisplayName("상태로 거른다: 숨긴 책은 판매 중인 책만 찾을 때 나오지 않는다")
    void searchSimilar_상태필터() {
        // when, then
        assertThat(vectorClient.searchSimilar("번아웃 직장인 휴식 회복 안내", ON_SALE, 5)).containsExactly(1L);
        assertThat(vectorClient.searchSimilar("번아웃 직장인 휴식 회복 안내", EnumSet.allOf(EbookStatus.class), 5))
                .containsExactly(3L, 1L);
    }

    @Test
    @DisplayName("topK보다 많이 맞아도 topK개만 돌려준다")
    void searchSimilar_topK() {
        // when, then
        assertThat(vectorClient.searchSimilar("번아웃 직장인 휴식 회복", EnumSet.allOf(EbookStatus.class), 1)).hasSize(1);
    }

    @Test
    @DisplayName("같은 전자책을 다시 색인하면 행이 늘지 않고 덮어쓴다: 내용이 바뀌면 예전 내용으로는 찾지 못한다")
    void index_같은책_덮어쓰기() {
        // when: 1번 책의 소개가 요리책으로 바뀌었다
        vectorClient.index(List.of(ebook(1L, "집밥 요리", "이요리", "쉬운 요리 레시피 모음")));

        // then
        assertThat(vectorClient.searchSimilar("요리 레시피", ON_SALE, 5)).containsExactly(1L);
        assertThat(vectorClient.searchSimilar("번아웃 직장인 휴식", ON_SALE, 5)).isEmpty();
    }

    @Test
    @DisplayName("모두 지우면 아무것도 찾지 못한다")
    void deleteAll_비움() {
        // when
        vectorClient.deleteAll();

        // then
        assertThat(vectorClient.searchSimilar("번아웃 직장인 휴식", EnumSet.allOf(EbookStatus.class), 5)).isEmpty();
    }

    private Ebook ebook(Long id, String title, String author, String description) {
        Ebook ebook = Ebook.builder().title(title).author(author).description(description).price(10000).salePrice(9000)
                .build();
        ReflectionTestUtils.setField(ebook, "id", id);
        return ebook;
    }
}
