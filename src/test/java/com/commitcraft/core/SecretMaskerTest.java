package com.commitcraft.core;

import com.commitcraft.core.security.SecretMasker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 脱敏是"本地模型之外的第二道防线"：模型可以换、可以跑在云上， 但密钥一旦进了提示词就再也收不回来。 */
class SecretMaskerTest {

    private static final String SK_KEY = "sk-abcdefghijklmnop1234567890";

    @Test
    @DisplayName("sk- 前缀的 API Key 被整体遮蔽")
    void masksSkToken() {
        String masked = SecretMasker.mask("String apiKey = \"" + SK_KEY + "\";");

        assertThat(masked).doesNotContain(SK_KEY);
        assertThat(masked).contains("***MASKED***");
        assertThat(SecretMasker.detect("String apiKey = \"" + SK_KEY + "\";")).contains("sk-token");
    }

    @Test
    @DisplayName("key = value 形式保留键名、只遮蔽值，便于模型理解上下文")
    void masksCredentialValueButKeepsKey() {
        String masked = SecretMasker.mask("password = \"hunter2secret\"");

        assertThat(masked).contains("password");
        assertThat(masked).doesNotContain("hunter2secret");
    }

    @Test
    @DisplayName("GitHub token 与 AWS AccessKey 都能识别")
    void masksVendorTokens() {
        assertThat(SecretMasker.mask("token: ghp_0123456789abcdefghijklmnopqrstuvwx"))
                .doesNotContain("ghp_0123456789abcdefghijklmnopqrstuvwx");
        assertThat(SecretMasker.mask("AKIAIOSFODNN7EXAMPLE"))
                .isEqualTo("***MASKED***");
    }

    @Test
    @DisplayName("JDBC URL 里的密码被遮蔽，主机与库名保留")
    void masksJdbcPassword() {
        String url = "jdbc:mysql://db.internal:3306/demo?user=root&password=Passw0rd!";

        String masked = SecretMasker.mask(url);

        assertThat(masked).doesNotContain("Passw0rd!");
        assertThat(masked).contains("db.internal:3306/demo");
        assertThat(masked).contains("***MASKED***");
    }

    @Test
    @DisplayName("普通代码不能被误伤 —— 误报会让提示词失去信息量")
    void doesNotTouchNormalCode() {
        String code = "bigDecimal = order.getAmount().multiply(rate);";

        assertThat(SecretMasker.mask(code)).isEqualTo(code);
        assertThat(SecretMasker.detect(code)).isEmpty();
    }

    @Test
    @DisplayName("null / 空串原样返回")
    void handlesNullAndEmpty() {
        assertThat(SecretMasker.mask(null)).isNull();
        assertThat(SecretMasker.mask("")).isEmpty();
        assertThat(SecretMasker.detect(null)).isEmpty();
    }

    @Test
    @DisplayName("detect 返回去重后的规则名，多个命中全部列出")
    void detectsMultipleRules() {
        String mixed = "apiKey=" + SK_KEY + "\naws " + "AKIAIOSFODNN7EXAMPLE";

        List<String> hits = SecretMasker.detect(mixed);

        assertThat(hits).contains("sk-token", "aws-ak");
        assertThat(hits).doesNotHaveDuplicates();
    }
}