package com.ryu.ebook.admin.event;

import com.ryu.ebook.ebook.domain.Ebook;

// 전자책이 등록되거나 바뀌었음을 검색 색인과 임베딩 쪽에 알립니다. 전자책을 바꾸는 트랜잭션 안에서 부릅니다.
public interface EbookChangeNotifier {

    void changed(Ebook ebook);
}
