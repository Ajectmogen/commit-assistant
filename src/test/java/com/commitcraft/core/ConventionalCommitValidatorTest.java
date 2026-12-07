package com.commitcraft.core;

import com.commitcraft.core.validate.ConventionalCommitValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 校验器是"模型产物能不能直接用"的守门人 —— 它必须既能放过合法提交， 又能把模型常见的几种脏输出（Markdown 包裹、开场白、超长标题）挡住。 */
class ConventionalCommitValidatorTest {

    private static final int MAX = 72;

    @Test
    @DisplayName("标准格式通过：带 scope 与感叹号")
    void acceptsStandardHeaders() {
        assertThat(ConventionalCommitValidator.validate("feat(order): 新增订单导出接口", MAX).valid()).isTrue();
        assertThat(ConventionalCommitValidator.validate("fix(api)!: 移除废弃字段", MAX).valid()).isTrue();
        assertThat(ConventionalCommitValidator.validate("chore: bump spring-boot to 3.2.5", MAX).valid()).isTrue();
        assertThat(ConventionalCommitValidator.validate("refactor: 抽取金额计算到 MoneyCalculator", MAX).valid())
                .isTrue();
    }

    @Test
    @DisplayName("缺冒号、type 不在白名单、标题过长都要被拦下")
    void rejectsMalformedMessages() {
        assertThat(ConventionalCommitValidator.validate("added order export api", MAX).valid()).isFalse();
        assertThat(ConventionalCommitValidator.validate("feature(order): 新增订单导出", MAX).valid()).isFalse();
        assertThat(ConventionalCommitValidator.validate("feat:没有空格", MAX).valid()).isFalse();
        assertThat(ConventionalCommitValidator.validate("feat: " + "长".repeat(MAX + 1), MAX).valid()).isFalse();
        assertThat(ConventionalCommitValidator.validate("feat: " + "长".repeat(MAX), MAX).valid()).isTrue();
    }

    @Test
    @DisplayName("空输入被拦下，且错误信息非空")
    void rejectsBlankInput() {
        ConventionalCommitValidator.Result result = ConventionalCommitValidator.validate("", MAX);

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).isNotEmpty();
    }

    @Test
    @DisplayName("normalize 剥掉 Markdown 代码块包裹")
    void normalizesCodeFence() {
        String raw = """
                ```
                feat(order): 新增订单导出接口
                ```""";

        assertThat(ConventionalCommitValidator.normalize(raw)).isEqualTo("feat(order): 新增订单导出接口");
    }

    @Test
    @DisplayName("normalize 后能通过校验：这是自修复链路的前提")
    void normalizedOutputPassesValidation() {
        String raw = "```text\nfix(order): 修复金额为空时的空指针\n```";

        String normalized = ConventionalCommitValidator.normalize(raw);
        assertThat(ConventionalCommitValidator.validate(normalized, MAX).valid()).isTrue();
        assertThat(ConventionalCommitValidator.validate(normalized, MAX).normalized()).isEqualTo(normalized);
    }

    @Test
    @DisplayName("normalize 保留 subject 与 body 之间的空行（曾经在这里踩过坑）")
    void keepsBlankLineBeforeBody() {
        String message = "fix(order): 修复金额为空\n\n- src/main/java/com/demo/OrderService.java";

        assertThat(ConventionalCommitValidator.normalize(message)).isEqualTo(message);
        assertThat(ConventionalCommitValidator.validate(message, MAX).valid()).isTrue();
    }

    @Test
    @DisplayName("连续多个空行压缩成一个，但要保住那一个")
    void compressesMultipleBlankLines() {
        String raw = "feat(order): 新增导出\n\n\n\n- a.java\n- b.java";

        assertThat(ConventionalCommitValidator.normalize(raw))
                .isEqualTo("feat(order): 新增导出\n\n- a.java\n- b.java");
    }

    @Test
    @DisplayName("extractType 取到头部 type，非法格式返回空串")
    void extractsType() {
        assertThat(ConventionalCommitValidator.extractType("fix(api)!: whatever")).isEqualTo("fix");
        assertThat(ConventionalCommitValidator.extractType("feat: add x")).isEqualTo("feat");
        assertThat(ConventionalCommitValidator.extractType("随便写点什么")).isEmpty();
    }

    @Test
    @DisplayName("白名单包含评测集用到的全部 type")
    void allowedTypesCoverEvalSet() {
        assertThat(ConventionalCommitValidator.allowedTypes())
                .contains("feat", "fix", "refactor", "perf", "test", "docs", "build", "ci", "style", "chore");
    }

    @Test
    @DisplayName("scope 写成完整路径时自动修剪成模块名")
    void trimsFullPathScope() {
        var r = ConventionalCommitValidator.validate(
                "fix(src/main/java/com/demo/order/OrderService.java): 金额为空时抛异常", MAX);
        assertThat(r.valid()).isTrue();
        assertThat(r.normalized()).startsWith("fix(order): ");
        assertThat(r.errors()).isEmpty();
    }

    @Test
    @DisplayName("scope 里的大写与非法字符被规范化，正文保持不变")
    void normalizesScopeCase() {
        var r = ConventionalCommitValidator.validate("docs(README.md): 补充使用说明\n\n- 第一步", MAX);
        assertThat(r.valid()).isTrue();
        assertThat(r.normalized()).isEqualTo("docs(readme): 补充使用说明\n\n- 第一步");
    }
}
