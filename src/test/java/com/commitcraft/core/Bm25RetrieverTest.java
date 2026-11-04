package com.commitcraft.core;

import com.commitcraft.core.retrieval.Bm25Retriever;
import com.commitcraft.core.retrieval.ScoredCommit;
import com.commitcraft.core.retrieval.Tokenizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 检索是 few-shot 的唯一信息来源，排序错了整条链路就学错了风格。 */
class Bm25RetrieverTest {

    private static final List<String> HISTORY = List.of(
            "fix(order): 修复订单金额为空导致的结算异常",
            "feat(cart): 新增购物车批量删除",
            "docs(readme): 更新本地部署说明",
            "perf(product): 商品详情页缓存热点数据，QPS 从 800 提升到 2400");

    @Test
    @DisplayName("中文查询能命中语义最近的历史提交")
    void ranksRelevantCommitFirst() {
        Bm25Retriever retriever = new Bm25Retriever(HISTORY);

        List<ScoredCommit> hits = retriever.search("订单 金额 为空 结算 异常 修复", 3);

        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).message()).contains("订单金额");
        assertThat(hits.get(0).source()).isEqualTo("bm25");
        assertThat(hits.get(0).score()).isGreaterThan(0.0);
    }

    @Test
    @DisplayName("英文查询命中文档更新类提交")
    void ranksByEnglishTerms() {
        Bm25Retriever retriever = new Bm25Retriever(HISTORY);

        List<ScoredCommit> hits = retriever.search("readme deploy docs", 2);

        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).message()).contains("readme");
    }

    @Test
    @DisplayName("topK 生效，返回条数不超过语料量")
    void respectsTopK() {
        Bm25Retriever retriever = new Bm25Retriever(HISTORY);

        assertThat(retriever.search("订单", 1)).hasSize(1);
        assertThat(retriever.search("订单", 100)).hasSizeLessThanOrEqualTo(HISTORY.size());
        assertThat(retriever.size()).isEqualTo(HISTORY.size());
    }

    @Test
    @DisplayName("空查询 / 无交集查询返回空列表而不是抛异常")
    void handlesEmptyQuery() {
        Bm25Retriever retriever = new Bm25Retriever(HISTORY);

        assertThat(retriever.search("", 3)).isEmpty();
        assertThat(retriever.search("   ", 3)).isEmpty();
        assertThat(retriever.search("zzzz_not_exist_token", 3)).isEmpty();
    }

    @Test
    @DisplayName("空语料构造不炸")
    void handlesEmptyCorpus() {
        Bm25Retriever retriever = new Bm25Retriever(List.of());

        assertThat(retriever.size()).isZero();
        assertThat(retriever.search("订单", 3)).isEmpty();
    }

    @Test
    @DisplayName("分词：驼峰被拆开，中文按 bigram 展开")
    void tokenizerSplitsCamelCaseAndCjk() {
        assertThat(Tokenizer.tokenize("OrderService")).contains("order", "service");

        List<String> cjk = Tokenizer.tokenize("订单金额");
        assertThat(cjk).contains("订单", "单金", "金额");
        assertThat(cjk).allMatch(t -> !t.isBlank());
    }
}