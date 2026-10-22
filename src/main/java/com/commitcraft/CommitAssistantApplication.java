package com.commitcraft;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 智能 Git 提交助手 —— 启动入口 */
@SpringBootApplication
public class CommitAssistantApplication {

    public static void main(String[] args) {
        SpringApplication.run(CommitAssistantApplication.class, args);
    }
}