package com.commitcraft.service;

import java.util.List;

/** 流式生成的"开场信息"：在第一个 token 到达之前就要推给前端，用于渲染 "已识别 N 个文件 / 命中 M 条历史提交"这类过程提示。 */
public record StreamContext(PreparedDiff prepared, List<String> retrieved) {
}