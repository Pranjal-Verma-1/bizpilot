package com.bizpilot.assistant;

import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;

public record GeminiClassification(AssistantOperation operation, AssistantLanguage language) {}
