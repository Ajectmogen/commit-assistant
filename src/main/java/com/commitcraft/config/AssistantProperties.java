package com.commitcraft.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "commitcraft")
public class AssistantProperties {

    private String provider = "mock";

    private final Ollama ollama = new Ollama();
    private final OpenAi openai = new OpenAi();
    private final Retrieval retrieval = new Retrieval();
    private final Generation generation = new Generation();
    private final Security security = new Security();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public Ollama getOllama() {
        return ollama;
    }

    public OpenAi getOpenai() {
        return openai;
    }

    public Retrieval getRetrieval() {
        return retrieval;
    }

    public Generation getGeneration() {
        return generation;
    }

    public Security getSecurity() {
        return security;
    }

    public static class Ollama {
        private String baseUrl = "http://localhost:11434";
        private String model = "qwen2.5-coder:7b";
        private String embedModel = "nomic-embed-text";
        private double temperature = 0.2;
        private int maxTokens = 400;
        private int timeoutSeconds = 120;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public String getEmbedModel() { return embedModel; }
        public void setEmbedModel(String embedModel) { this.embedModel = embedModel; }
        public double getTemperature() { return temperature; }
        public void setTemperature(double temperature) { this.temperature = temperature; }
        public int getMaxTokens() { return maxTokens; }
        public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    }

    public static class OpenAi {
        private String baseUrl = "https://api.deepseek.com/v1";
        private String apiKey = "";
        private String model = "deepseek-chat";
        private double temperature = 0.2;
        private int maxTokens = 400;
        private int timeoutSeconds = 60;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public double getTemperature() { return temperature; }
        public void setTemperature(double temperature) { this.temperature = temperature; }
        public int getMaxTokens() { return maxTokens; }
        public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
    }

    public static class Retrieval {
        private String mode = "bm25";
        private int topK = 3;
        private int maxHistory = 500;
        private String historyPath = "";

        public String getMode() { return mode; }
        public void setMode(String mode) { this.mode = mode; }
        public int getTopK() { return topK; }
        public void setTopK(int topK) { this.topK = topK; }
        public int getMaxHistory() { return maxHistory; }
        public void setMaxHistory(int maxHistory) { this.maxHistory = maxHistory; }
        public String getHistoryPath() { return historyPath; }
        public void setHistoryPath(String historyPath) { this.historyPath = historyPath; }
    }

    public static class Generation {
        private int maxSubjectLength = 72;
        private String language = "en";
        private int maxDiffChars = 6000;
        private int maxLinesPerFile = 40;
        private int repairAttempts = 1;
        private boolean cacheEnabled = true;
        private int cacheSize = 256;

        public int getMaxSubjectLength() { return maxSubjectLength; }
        public void setMaxSubjectLength(int maxSubjectLength) { this.maxSubjectLength = maxSubjectLength; }
        public String getLanguage() { return language; }
        public void setLanguage(String language) { this.language = language; }
        public int getMaxDiffChars() { return maxDiffChars; }
        public void setMaxDiffChars(int maxDiffChars) { this.maxDiffChars = maxDiffChars; }
        public int getMaxLinesPerFile() { return maxLinesPerFile; }
        public void setMaxLinesPerFile(int maxLinesPerFile) { this.maxLinesPerFile = maxLinesPerFile; }
        public int getRepairAttempts() { return repairAttempts; }
        public void setRepairAttempts(int repairAttempts) { this.repairAttempts = repairAttempts; }
        public boolean isCacheEnabled() { return cacheEnabled; }
        public void setCacheEnabled(boolean cacheEnabled) { this.cacheEnabled = cacheEnabled; }
        public int getCacheSize() { return cacheSize; }
        public void setCacheSize(int cacheSize) { this.cacheSize = cacheSize; }
    }

    public static class Security {
        private boolean maskSecrets = true;

        public boolean isMaskSecrets() { return maskSecrets; }
        public void setMaskSecrets(boolean maskSecrets) { this.maskSecrets = maskSecrets; }
    }
}