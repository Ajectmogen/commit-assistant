package com.commitcraft.core.security;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 敏感信息脱敏 */
public final class SecretMasker {

    private static final String MASK = "***MASKED***";

    private record Rule(String name, Pattern pattern, Function<MatchResult, String> replacer) {
    }

    private static final List<Rule> RULES = List.of(
            // OpenAI / DeepSeek 风格 sk- 前缀
            new Rule("sk-token",
                    Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}\\b"),
                    m -> MASK),
            // GitHub token
            new Rule("github-token",
                    Pattern.compile("\\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\\b"),
                    m -> MASK),
            // AWS AccessKeyId
            new Rule("aws-ak",
                    Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),
                    m -> MASK),
            // 阿里云风格 AccessKeyId
            new Rule("aliyun-ak",
                    Pattern.compile("\\bLTAI[0-9A-Za-z]{12,}\\b"),
                    m -> MASK),
            // PEM 私钥块
            new Rule("private-key",
                    Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"),
                    m -> "-----BEGIN PRIVATE KEY----- " + MASK + " -----END PRIVATE KEY-----"),
            // key = value 形式：保留 key 名，遮蔽值
            new Rule("credential",
                    Pattern.compile(
                            "(?i)\\b(password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key|secret[_-]?key)"
                                    + "(\\s*[:=]\\s*)([\"']?)([^\\s\"',;]{6,})\\3"),
                    m -> m.group(1) + m.group(2) + m.group(3) + MASK + m.group(3)),
            // JDBC URL 里的密码
            new Rule("jdbc-password",
                    Pattern.compile("(?i)(jdbc:[a-z0-9]+://[^\\s]*?password=)([^&\\s]+)"),
                    m -> m.group(1) + MASK)
    );

    private SecretMasker() {
    }

    public static String mask(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        String result = raw;
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(result);
            result = matcher.replaceAll(rule.replacer());
        }
        return result;
    }

    /** 只做检测、返回命中的规则名，用于在接口响应里提示"我们拦住了哪些敏感信息"。 */
    public static List<String> detect(String raw) {
        List<String> hits = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return hits;
        }
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(raw).find() && !hits.contains(rule.name())) {
                hits.add(rule.name());
            }
        }
        return hits;
    }
}