package com.commitcraft.core;

import com.commitcraft.core.diff.DiffFilter;
import com.commitcraft.core.diff.DiffParser;
import com.commitcraft.core.diff.FileDiff;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 解析与过滤是整条链路的地基：解析错一行，后面提示词、检索、评测全部跟着错 */
class DiffParserTest {

    private static final String MODIFIED = """
            diff --git a/src/main/java/com/demo/order/OrderService.java b/src/main/java/com/demo/order/OrderService.java
            index 3f1a2b9..7c2d4e1 100644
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

    @Test
    @DisplayName("解析修改文件：路径、类型、增删行数、符号")
    void parsesModifiedFile() {
        List<FileDiff> files = DiffParser.parse(MODIFIED);

        assertThat(files).hasSize(1);
        FileDiff file = files.get(0);
        assertThat(file.path()).isEqualTo("src/main/java/com/demo/order/OrderService.java");
        assertThat(file.changeType()).isEqualTo(FileDiff.ChangeType.MODIFIED);
        assertThat(file.addedLines()).isEqualTo(4);
        assertThat(file.removedLines()).isEqualTo(1);
        assertThat(file.changedLines()).isEqualTo(5);
        assertThat(file.symbols()).contains("OrderService");
    }

    @Test
    @DisplayName("行数按实际扫描统计，不信 hunk 头里的计数")
    void countsLinesByScanningNotHeader() {
        String lyingDiff = """
                diff --git a/A.java b/A.java
                --- a/A.java
                +++ b/A.java
                @@ -1,99 +1,99 @@
                +one
                +two
                """;

        FileDiff file = DiffParser.parse(lyingDiff).get(0);
        assertThat(file.addedLines()).isEqualTo(2);
        assertThat(file.removedLines()).isZero();
    }

    @Test
    @DisplayName("新增文件：从 /dev/null 识别为 ADDED")
    void detectsAddedFile() {
        String newFile = """
                diff --git a/src/main/java/com/demo/config/RedisConfig.java b/src/main/java/com/demo/config/RedisConfig.java
                new file mode 100644
                index 0000000..e69de29
                --- /dev/null
                +++ b/src/main/java/com/demo/config/RedisConfig.java
                @@ -0,0 +1,2 @@
                +public class RedisConfig {
                +}
                """;

        FileDiff file = DiffParser.parse(newFile).get(0);
        assertThat(file.changeType()).isEqualTo(FileDiff.ChangeType.ADDED);
        assertThat(file.path()).isEqualTo("src/main/java/com/demo/config/RedisConfig.java");
        assertThat(file.addedLines()).isEqualTo(2);
    }

    @Test
    @DisplayName("删除文件：识别为 DELETED")
    void detectsDeletedFile() {
        String deleted = """
                diff --git a/src/main/java/com/demo/Legacy.java b/src/main/java/com/demo/Legacy.java
                deleted file mode 100644
                --- a/src/main/java/com/demo/Legacy.java
                +++ /dev/null
                @@ -1,1 +0,0 @@
                -public class Legacy {}
                """;

        FileDiff file = DiffParser.parse(deleted).get(0);
        assertThat(file.changeType()).isEqualTo(FileDiff.ChangeType.DELETED);
        assertThat(file.removedLines()).isEqualTo(1);
        assertThat(file.isDeleted()).isTrue();
    }

    @Test
    @DisplayName("多文件：按顺序切分，绝不串行")
    void splitsMultipleFiles() {
        String two = MODIFIED + """
                diff --git a/pom.xml b/pom.xml
                --- a/pom.xml
                +++ b/pom.xml
                @@ -8,7 +8,7 @@
                -    <version>3.2.4</version>
                +    <version>3.2.5</version>
                """;

        List<FileDiff> files = DiffParser.parse(two);
        assertThat(files).hasSize(2);
        assertThat(files.get(0).path()).endsWith("OrderService.java");
        assertThat(files.get(1).path()).isEqualTo("pom.xml");
        assertThat(files.get(1).addedLines()).isEqualTo(1);
        assertThat(files.get(1).removedLines()).isEqualTo(1);
    }

    @Test
    @DisplayName("非 diff 文本与空输入都不能炸")
    void toleratesGarbageInput() {
        assertThat(DiffParser.parse(null)).isEmpty();
        assertThat(DiffParser.parse("")).isEmpty();
        assertThat(DiffParser.parse("   ")).isEmpty();
        assertThat(DiffParser.parse("这不是 diff，只是一段话")).isEmpty();
    }

    @Test
    @DisplayName("过滤：锁文件与依赖目录被剔除，业务代码保留")
    void filtersNoiseFiles() {
        String mixed = """
                diff --git a/package-lock.json b/package-lock.json
                --- a/package-lock.json
                +++ b/package-lock.json
                @@ -1,1 +1,1 @@
                -{"lockfileVersion": 2}
                +{"lockfileVersion": 3}
                diff --git a/node_modules/left-pad/index.js b/node_modules/left-pad/index.js
                --- a/node_modules/left-pad/index.js
                +++ b/node_modules/left-pad/index.js
                @@ -1,1 +1,1 @@
                -module.exports = 1;
                +module.exports = 2;
                diff --git a/src/main/java/com/demo/order/OrderService.java b/src/main/java/com/demo/order/OrderService.java
                --- a/src/main/java/com/demo/order/OrderService.java
                +++ b/src/main/java/com/demo/order/OrderService.java
                @@ -1,1 +1,1 @@
                -    private int a;
                +    private int b;
                """;

        DiffFilter.Result result = DiffFilter.filter(DiffParser.parse(mixed));

        assertThat(result.kept()).hasSize(1);
        assertThat(result.kept().get(0).path()).endsWith("OrderService.java");
        assertThat(result.skipped()).hasSize(2);
        assertThat(result.skippedCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("过滤：纯格式/空白变更应当被识别出来")
    void filtersWhitespaceOnlyChange() {
        String reformat = """
                diff --git a/A.java b/A.java
                --- a/A.java
                +++ b/A.java
                @@ -1,2 +1,2 @@
                -	    int value = 1;
                +        int value = 1;
                """;

        DiffFilter.Result result = DiffFilter.filter(DiffParser.parse(reformat));
        assertThat(result.skipped()).hasSize(1);
        assertThat(result.kept()).isEmpty();
    }
}