package com.commitcraft.service;

import com.commitcraft.config.AssistantProperties;
import com.commitcraft.core.diff.DiffFilter;
import com.commitcraft.core.diff.DiffParser;
import com.commitcraft.core.diff.DiffRender;
import com.commitcraft.core.diff.FileDiff;
import com.commitcraft.core.security.SecretMasker;
import com.commitcraft.core.token.TokenEstimator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class DiffIntake {

    private static final Logger log = LoggerFactory.getLogger(DiffIntake.class);

    private static final int MAX_QUERY_FILES = 12;
    private static final int MAX_QUERY_SYMBOLS = 10;
    private static final int MAX_SKIPPED_SAMPLE = 5;

    private final AssistantProperties props;

    public DiffIntake(AssistantProperties props) {
        this.props = props;
    }

    public PreparedDiff prepare(String rawDiff) {
        String raw = rawDiff == null ? "" : rawDiff;

        List<String> masked = List.of();
        String working = raw;
        if (props.getSecurity().isMaskSecrets()) {
            masked = SecretMasker.detect(raw);
            working = SecretMasker.mask(raw);
        }

        List<FileDiff> parsed = DiffParser.parse(working);
        DiffFilter.Result filtered = DiffFilter.filter(parsed);
        List<FileDiff> kept = filtered.kept();

        // 兜底：如果过滤把整个 diff 都吃掉了（例如这是一次纯格式化提交，
        // 或者只改了 lock 文件），必须把内容放回来，否则用户会收到
        // "没有可分析的代码变更" —— 而实际上是他刚刚真的提交了东西。
        boolean fellBack = false;
        if (kept.isEmpty() && !parsed.isEmpty()) {
            kept = parsed;
            fellBack = true;
        }
        if (fellBack) {
            // 过滤规则太狠，已回退到未过滤的结果；skipped 仍然如实上报，便于排查
            log.warn("diff 过滤后为空，已回退使用未过滤文件，共 {} 个", parsed.size());
        }

        int added = 0;
        int removed = 0;
        for (FileDiff f : kept) {
            added += f.addedLines();
            removed += f.removedLines();
        }

        AssistantProperties.Generation gen = props.getGeneration();
        String rendered = DiffRender.render(kept, gen.getMaxDiffChars(), gen.getMaxLinesPerFile());

        List<String> skippedSample = filtered.skipped().size() <= MAX_SKIPPED_SAMPLE
                ? filtered.skipped()
                : filtered.skipped().subList(0, MAX_SKIPPED_SAMPLE);

        return new PreparedDiff(
                rendered,
                kept.size(),
                added,
                removed,
                filtered.skippedCount(),
                List.copyOf(skippedSample),
                List.copyOf(masked),
                TokenEstimator.estimate(rendered),
                buildQuery(kept),
                raw.length());
    }

    /** 用"路径 + 符号"构造检索 query，而不是把整个 diff 丢给检索器 */
    private String buildQuery(List<FileDiff> files) {
        Set<String> parts = new LinkedHashSet<>();
        int fileLimit = Math.min(files.size(), MAX_QUERY_FILES);
        for (int i = 0; i < fileLimit; i++) {
            FileDiff f = files.get(i);
            parts.add(baseName(f.path()));
            String parent = parentDir(f.path());
            if (!parent.isEmpty()) {
                parts.add(parent);
            }
        }
        int symbolCount = 0;
        for (FileDiff f : files) {
            for (String symbol : f.symbols()) {
                if (symbolCount++ >= MAX_QUERY_SYMBOLS) {
                    break;
                }
                parts.add(symbol);
            }
            if (symbolCount >= MAX_QUERY_SYMBOLS) {
                break;
            }
        }
        return String.join(" ", parts);
    }

    private String baseName(String path) {
        int dot = path.lastIndexOf('.');
        String name = dot > path.lastIndexOf('/') ? path.substring(0, dot) : path;
        int slash = name.lastIndexOf('/');
        return slash < 0 ? name : name.substring(slash + 1);
    }

    private String parentDir(String path) {
        int slash = path.lastIndexOf('/');
        if (slash <= 0) {
            return "";
        }
        String dir = path.substring(0, slash);
        int prev = dir.lastIndexOf('/');
        return prev < 0 ? dir : dir.substring(prev + 1);
    }

    public List<FileDiff> parseOnly(String rawDiff) {
        return DiffFilter.filter(DiffParser.parse(rawDiff == null ? "" : rawDiff)).kept();
    }

    public List<String> skippedOf(String rawDiff) {
        return new ArrayList<>(DiffFilter.filter(DiffParser.parse(rawDiff == null ? "" : rawDiff)).skipped());
    }
}