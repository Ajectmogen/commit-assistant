package com.commitcraft.core.retrieval;

import java.util.List;

public interface CommitRetriever {

    String name();

    List<ScoredCommit> search(String query, int topK);

    int size();
}