package com.commitcraft.core;

import com.commitcraft.core.prompt.PromptBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 提示词结构回归测试，固定参考样本、diff、补充说明三者的顺序。 */
class PromptBuilderTest {

    private static final String DIFF = "Files changed: 1 (+1 / -0)\n"
            + "src/main/java/com/demo/order/OrderService.java [MODIFIED] +1/-0 symbols: OrderService\n"
            + "+        if (order.getAmount() == null) {";

    private final PromptBuilder builder = new PromptBuilder(72, "en");

    @Test
    @DisplayName("历史样本排在 diff 之前，diff 是全篇最后的依据材料")
    void historyComesBeforeDiff() {
        String prompt = builder.userPrompt(DIFF, List.of("feat(order): support partial refund in order service"), null);

        int history = prompt.indexOf("support partial refund");
        int diff = prompt.indexOf("```diff");

        assertThat(history).isGreaterThanOrEqualTo(0);
        assertThat(diff).isGreaterThan(history);
        assertThat(prompt.indexOf("请只根据上面这段 diff")).isGreaterThan(diff);
    }

    @Test
    @DisplayName("没有历史样本时不出现参考章节")
    void noHistoryNoSection() {
        String prompt = builder.userPrompt(DIFF, List.of(), null);

        assertThat(prompt).doesNotContain("下面是这个仓库历史上的几条提交信息");
        assertThat(prompt).contains("```diff");
    }

    @Test
    @DisplayName("补充说明排在 diff 之后，能被模型当作最后指令读到")
    void noteAfterDiff() {
        String prompt = builder.userPrompt(DIFF, null, "这次只是补注释");

        assertThat(prompt.indexOf("这次只是补注释")).isGreaterThan(prompt.indexOf("```diff"));
    }

    @Test
    @DisplayName("只改注释的 diff 会额外补充一句事实")
    void commentOnlyHintsDocs() {
        String commentOnly = "Files changed: 1 (+2 / -0)\n"
                + "src/main/java/com/demo/order/OrderService.java [MODIFIED] +2/-0 symbols: OrderService\n"
                + "+    /** 按 6% 费率结算 */\n"
                + "+    // 金额由调用方保证非空";

        assertThat(PromptBuilder.isCommentOnly(commentOnly)).isTrue();
        assertThat(builder.userPrompt(commentOnly, null, null)).contains("只涉及注释与说明文字");
    }

    @Test
    @DisplayName("有代码改动的 diff 不加这句提示")
    void codeChangeHasNoDocsHint() {
        assertThat(PromptBuilder.isCommentOnly(DIFF)).isFalse();
        assertThat(builder.userPrompt(DIFF, null, null)).doesNotContain("只涉及注释与说明文字");
    }
}