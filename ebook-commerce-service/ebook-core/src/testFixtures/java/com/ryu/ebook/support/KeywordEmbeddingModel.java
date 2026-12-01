package com.ryu.ebook.support;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * 테스트용 임베딩 모델. 실제 모델(Ollama) 없이 결과가 늘 같은 벡터를 만듭니다.
 * 글을 낱말로 나눠 낱말마다 정해진 칸에 1을 더하고 길이를 1로 맞춥니다. 같은 낱말이 많이 겹칠수록 두 벡터의 코사인 유사도가 높습니다.
 * 뜻을 이해하지는 못하므로, 벡터 저장소가 "가까운 벡터를 찾는다"는 동작만 확인하는 데 씁니다.
 */
public class KeywordEmbeddingModel implements EmbeddingModel {

    private final int dimensions;

    public KeywordEmbeddingModel(int dimensions) {
        this.dimensions = dimensions;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new ArrayList<>();
        List<String> texts = request.getInstructions();
        for (int i = 0; i < texts.size(); i++) {
            embeddings.add(new Embedding(vectorOf(texts.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return vectorOf(document.getText());
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    private float[] vectorOf(String text) {
        float[] vector = new float[dimensions];
        for (String word : text.toLowerCase().split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                vector[Math.floorMod(word.hashCode(), dimensions)] += 1f;
            }
        }
        double norm = 0;
        for (float value : vector) {
            norm += value * value;
        }
        if (norm == 0) {
            // 낱말이 하나도 없으면 0 벡터가 되어 코사인 거리를 계산할 수 없습니다. 아무 칸에나 값을 둡니다.
            vector[0] = 1f;
            return vector;
        }
        float length = (float) Math.sqrt(norm);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= length;
        }
        return vector;
    }
}
