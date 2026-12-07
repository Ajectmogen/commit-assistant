package com.commitcraft.core;

import com.commitcraft.core.diff.DiffFilter;
import com.commitcraft.core.diff.DiffParser;
import com.commitcraft.core.diff.DiffRender;
import com.commitcraft.core.diff.FileDiff;
import com.commitcraft.core.llm.MockClient;
import com.commitcraft.core.validate.ConventionalCommitValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** MockClient 是默认 provider，前端演示、评测集和无 GPU 环境都依赖它。 */
class MockClientTest {

    private static final String FIX_DIFF = """
            diff --git a/src/main/java/com/demo/order/OrderService.java b/src/main/java/com/demo/order/OrderService.java
            --- a/src/main/java/com/demo/order/OrderService.java
            +++ b/src/main/java/com/demo/order/OrderService.java
            @@ -42,7 +42,9 @@ public class OrderService {
                 public BigDecimal settle(Order order) {
            -        return order.getAmount().multiply(rate);
            +        if (order.getAmount() == null) {
            +            throw new BizException("订单金额为空");
            +        }
            +        return order.getAmount().multiply(rate);
                 }
             }
            """;

    private static final String FEAT_DIFF = """
            diff --git a/src/main/java/com/demo/mq/PaymentSuccessConsumer.java b/src/main/java/com/demo/mq/PaymentSuccessConsumer.java
            new file mode 100644
            --- /dev/null
            +++ b/src/main/java/com/demo/mq/PaymentSuccessConsumer.java
            @@ -0,0 +1,4 @@
            +package com.demo.mq;
            +
            +public class PaymentSuccessConsumer {
            +}
            """;

    private static String promptOf(String rawDiff) {
        List<FileDiff> files = DiffFilter.filter(DiffParser.parse(rawDiff)).kept();
        return DiffRender.render(files, 4000);
    }

    @Test
    @DisplayName("修复类 diff 产出 fix 并且通过格式校验")
    void producesValidFixMessage() {
        // 按运行时提示词结构拼接，修复意图放在补充说明里
        String prompt = "下面是这个仓库历史上的几条提交信息，只用来对齐风格，不要复用其中的内容：\n"
                + "1. chore(build): 升级 maven 插件版本\n"
                + "\n以下是本次要写的代码变更：\n\n```diff\n" + promptOf(FIX_DIFF) + "\n```\n"
                + "\n提交者补充说明（优先采纳）：\n修复订单金额为空导致的空指针\n"
                + "\n请只根据上面这段 diff 输出一条提交信息，不要照搬历史里的模块名或动作。";

        String message = new MockClient().compose(prompt);

        assertThat(message).startsWith("fix(");
        assertThat(ConventionalCommitValidator.validate(message, 72).valid()).isTrue();
        assertThat(ConventionalCommitValidator.extractType(message)).isEqualTo("fix");
    }

    @Test
    @DisplayName("新增文件产出 feat")
    void producesFeatForAddedFile() {
        String message = new MockClient().compose(promptOf(FEAT_DIFF));

        assertThat(ConventionalCommitValidator.extractType(message)).isEqualTo("feat");
        assertThat(ConventionalCommitValidator.validate(message, 72).valid()).isTrue();
    }

    @Test
    @DisplayName("确定性：同样的提示词两次调用结果完全一致")
    void isDeterministic() {
        MockClient client = new MockClient();
        String prompt = promptOf(FIX_DIFF);

        assertThat(client.compose(prompt)).isEqualTo(client.compose(prompt));
        assertThat(client.chat("sys", prompt)).isEqualTo(client.chat("sys", prompt));
    }

    @Test
    @DisplayName("历史提交参考章节不能把 feat 污染成 fix")
    void retrievalSectionDoesNotPolluteType() {
        String polluted = "下面是这个仓库历史上的几条提交信息，只用来对齐风格，不要复用其中的内容：\n"
                + "1. fix(order): 修复订单金额为空导致的结算异常\n"
                + "2. fix(api): 修复参数校验异常未返回字段名\n"
                + "\n以下是本次要写的代码变更：\n\n```diff\n" + promptOf(FEAT_DIFF) + "\n```\n"
                + "\n请只根据上面这段 diff 输出一条提交信息，不要照搬历史里的模块名或动作。";

        String message = new MockClient().compose(polluted);

        assertThat(ConventionalCommitValidator.extractType(message)).isEqualTo("feat");
        assertThat(message).doesNotContain("fix(order)");
    }

    @Test
    @DisplayName("level=\"debug\" 不能被当成 bug 关键词")
    void debugIsNotABugKeyword() {
        String logback = """
                diff --git a/src/main/resources/logback-spring.xml b/src/main/resources/logback-spring.xml
                --- a/src/main/resources/logback-spring.xml
                +++ b/src/main/resources/logback-spring.xml
                @@ -4,3 +4,3 @@
                -    <root level="DEBUG">
                +    <root level="INFO">
                         <appender-ref ref="CONSOLE"/>
                     </root>
                """;

        String message = new MockClient().compose(promptOf(logback));

        assertThat(ConventionalCommitValidator.extractType(message)).isEqualTo("chore");
    }

    @Test
    @DisplayName("name() 用于缓存 key 与日志，必须稳定")
    void exposesStableName() {
        assertThat(new MockClient().name()).isEqualTo("mock");
    }
}