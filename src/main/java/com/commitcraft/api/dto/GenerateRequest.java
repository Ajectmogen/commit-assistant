package com.commitcraft.api.dto;

import jakarta.validation.constraints.NotBlank;

/** 生成请求。 */
public record GenerateRequest(@NotBlank(message = "diff 不能为空") String diff, String note) {
}