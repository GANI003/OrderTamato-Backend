package com.tomatolive.support.llm;

import java.util.List;

public record LlmResult(String answer, List<String> toolsCalled) {}
