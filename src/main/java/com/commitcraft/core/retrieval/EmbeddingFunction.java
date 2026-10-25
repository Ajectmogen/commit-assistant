package com.commitcraft.core.retrieval;

/** 文本向量化函数 */
public interface EmbeddingFunction {

    float[] embed(String text) throws Exception;

    String model();
}