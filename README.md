# commit-assistant

把 `git diff` 写成一条 Conventional Commit，模型跑在本机（Ollama）或者任意 OpenAI 兼容接口上。

做这个是因为我自己提交经常写 `update`、`fix bug`，过两周回头看 log 完全记不起改了什么。与其每次想 prefix，不如让模型照着仓库里已有的提交风格写一条，再拿规则校验一遍。

## 跑起来

JDK 17，Maven 3.6+。

```bash
mvn -DskipTests package      # 依赖下载慢的话：mvn -s settings-mirror.xml -DskipTests package
java -jar target/commit-assistant.jar
```

打开 http://localhost:8099 ，左边粘一段 diff，点生成。

默认 `commitcraft.provider=mock`，用一个规则实现顶替模型，不需要装任何模型就能看到整条链路（解析 → 过滤 → 检索 → 拼提示词 → 校验）。想接真模型，改 `src/main/resources/application.yml`：

```yaml
commitcraft:
  provider: ollama          # 或 openai-compatible
  ollama:
    base-url: http://localhost:11434
    model: qwen2.5-coder:1.5b
```

`openai-compatible` 走的是 `/chat/completions`，DeepSeek、通义、Moonshot、vLLM 都是这个协议，填 base-url 和 api-key 就能用。模型名、温度、超时都在同一个文件里。

## 接口

- `POST /api/commit` —— 传 `{"diff": "...", "note": "可选"}`，返回提交信息、校验结果、以及这次进去的上下文统计（文件数、裁剪后字符数、脱敏了几处）
- `POST /api/commit/stream` —— 同样的参数，SSE 流式返回，事件顺序是 `meta` → 若干 `delta` → `done`
- `POST /api/eval` —— 跑 `src/main/resources/samples/eval-set.txt` 里的 30 条用例，给出合规率和 type 命中率
- `GET /api/stats` —— 当前 provider、检索模式、语料条数、缓存条数

## 接到真实 git

`tools/commitcraft.py` 从暂存区读取 `git diff`，交给本地服务生成提交信息。三个常用命令：

```bat
python tools\commitcraft.py suggest
python tools\commitcraft.py commit
python tools\commitcraft.py install path\to\repo
```

`suggest` 只打印建议，`commit` 用生成结果直接提交，`install` 在目标仓库写入 prepare-commit-msg 钩子，执行 `git commit` 时自动填好草稿。用了 `-m` 时钩子不介入；服务没启动或超时会静默跳过，不让提交失败。安装步骤和 IDEA External Tools、VS Code tasks 的配置见 [docs/真实接入.md](docs/真实接入.md)。

## 代码在哪儿

```
core/diff/        diff 解析、噪声过滤、按预算渲染
core/retrieval/   BM25、向量检索、RRF 混合
core/prompt/      提示词拼装与自修复
core/llm/         Ollama / OpenAI 兼容 / Mock 三个实现
core/validate/    Conventional Commits 校验
service/          组装：预处理 → 检索 → 生成 → 校验 → 缓存
```

检索的语料默认是 `src/main/resources/samples/commit-history.txt`（68 条示例提交）。换成自己仓库的历史更准：

```bash
git log --pretty=format:%s -n 500 > my-history.txt
```

然后把 `commitcraft.retrieval.history-path` 指过去。

## 已知问题

- 本机 16G 内存 + 8G 显存跑 7B 会 OOM，只能用 1.5B，效果明显下降。30 条用例合规 27/30，type 命中在 15~18/30 之间波动，主要是 1.5B 对 type 白名单的服从度不稳定；调整提示词和归一化规则之前合规约 21/30。
- 检索默认只用 BM25。向量检索要 Ollama 的 `nomic-embed-text`，第一次请求会逐条 embed，68 条大概一分钟，所以默认没开。
- IDE 集成用 External Tools 和 prepare-commit-msg 钩子实现，没有单独做插件。
- `samples/eval-set.txt` 是我自己写的 30 条，覆盖面有限，不能当通用指标。
