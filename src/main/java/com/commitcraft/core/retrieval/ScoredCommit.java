package com.commitcraft.core.retrieval;

/** 一条带分数的检索结果。 */
public record ScoredCommit(String message, double score, String source) {
}