package com.commitcraft.core.llm;

import java.util.function.Consumer;

/** 大模型客户端抽象 */
public interface LlmClient {

    String name();

    /** 同步生成。 */
    String chat(String system, String user);

    /** 流式生成：每收到一个增量片段回调一次。 */
    void chatStream(String system, String user, Consumer<String> onDelta);
}