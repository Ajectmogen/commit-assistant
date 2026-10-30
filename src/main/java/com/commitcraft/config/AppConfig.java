package com.commitcraft.config;

import com.commitcraft.core.llm.LlmClient;
import com.commitcraft.core.llm.MockClient;
import com.commitcraft.core.llm.OllamaClient;
import com.commitcraft.core.llm.OllamaEmbeddingFunction;
import com.commitcraft.core.llm.OpenAiCompatClient;
import com.commitcraft.core.prompt.PromptBuilder;
import com.commitcraft.core.retrieval.EmbeddingFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 手工装配核心组件 */
@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
public class AppConfig {

    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    /** 按配置选择模型实现 */
    @Bean
    public LlmClient llmClient(AssistantProperties props) {
        String provider = props.getProvider() == null ? "mock" : props.getProvider().trim().toLowerCase();
        LlmClient client;
        switch (provider) {
            case "ollama" -> {
                AssistantProperties.Ollama o = props.getOllama();
                client = new OllamaClient(o.getBaseUrl(), o.getModel(), o.getTemperature(),
                        o.getMaxTokens(), Duration.ofSeconds(o.getTimeoutSeconds()));
            }
            case "openai-compatible", "openai" -> {
                AssistantProperties.OpenAi o = props.getOpenai();
                client = new OpenAiCompatClient(o.getBaseUrl(), o.getApiKey(), o.getModel(),
                        o.getTemperature(), o.getMaxTokens(), Duration.ofSeconds(o.getTimeoutSeconds()));
            }
            case "mock" -> client = new MockClient();
            default -> {
                log.warn("未知的 provider={}，已回退到 mock（可选值：mock / ollama / openai-compatible）", provider);
                client = new MockClient();
            }
        }
        log.info("LLM 提供方已装配: {} (provider={})", client.name(), provider);
        return client;
    }

    @Bean
    public PromptBuilder promptBuilder(AssistantProperties props) {
        return new PromptBuilder(props.getGeneration().getMaxSubjectLength(),
                props.getGeneration().getLanguage());
    }

    /** 向量化函数 */
    @Bean
    public EmbeddingFunction embeddingFunction(AssistantProperties props) {
        AssistantProperties.Ollama o = props.getOllama();
        return new OllamaEmbeddingFunction(o.getBaseUrl(), o.getEmbedModel(),
                Duration.ofSeconds(Math.max(10, o.getTimeoutSeconds())));
    }

    /** 模型调用专用线程池 */
    @Bean(name = "modelExecutor", destroyMethod = "shutdown")
    public ExecutorService modelExecutor() {
        return Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "commit-generate");
            t.setDaemon(true);
            return t;
        });
    }
}