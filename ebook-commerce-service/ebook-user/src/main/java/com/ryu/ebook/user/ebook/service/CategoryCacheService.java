package com.ryu.ebook.user.ebook.service;

import com.ryu.ebook.category.repository.CategoryRepository;
import com.ryu.ebook.global.cache.CatalogCacheNames;
import com.ryu.ebook.user.ebook.dto.CategoryOption;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 분류 목록 캐시. 목록, 검색, 상세 화면이 모두 분류 이름을 쓰는데 분류는 거의 바뀌지 않습니다.
 * EbookQueryService 안에 두지 않고 빈을 나눈 이유: @Cacheable은 프록시로 동작해서,
 * 같은 클래스 안에서 부르면(this.categoryOptions()) 캐시를 거치지 않기 때문입니다.
 */
@Service
@RequiredArgsConstructor
public class CategoryCacheService {

    private final CategoryRepository categoryRepository;

    @Cacheable(cacheNames = CatalogCacheNames.CATEGORIES, key = CatalogCacheNames.KEY_EXPRESSION)
    @Transactional(readOnly = true)
    public List<CategoryOption> options() {
        return categoryRepository.findAllByOrderBySortOrderAsc().stream().map(CategoryOption::from).toList();
    }
}
