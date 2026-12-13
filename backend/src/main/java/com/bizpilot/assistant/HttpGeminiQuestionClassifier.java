package com.bizpilot.assistant;

import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class HttpGeminiQuestionClassifier implements GeminiQuestionClassifier {

  private static final String SYSTEM_PROMPT =
      """
      You route a retail shop owner's question for BizPilot into one of 5 read-only operations or UNSUPPORTED, and detect whether the question is in ENGLISH or Roman-script HINGLISH.
      Operations:
      - TODAY_SALES_AND_COLLECTIONS: Questions about today's sales total, how many receipts/bills happened today, and how much money/cash/payment was received today (e.g., "Aaj kitni bikri hui aur kitna paisa mila?", "How much did we sell today?", "Aaj kitna cash aaya?").
      - REORDER_STOCK_REVIEW: Questions about which products are low on stock, out of stock, need restocking, or should be reviewed for reorder (e.g., "Kaunse products reorder ke liye review karun?", "What should I reorder?", "What should I restock?", "Kaun sa maal khatam ho raha hai?").
      - OVERDUE_CUSTOMERS: Questions specifically asking which customers or payments are overdue, late, or past their due date (e.g., "Kin customers ka paisa overdue hai?", "Kiski payment late hai?", "Which payments are overdue?", "Which customers have overdue receipts?").
      - OUTSTANDING_CUSTOMERS: Broad questions asking who still owes money, who has any unpaid/pending/outstanding balance regardless of due date (e.g., "Who still owes me money?", "Who has an outstanding balance?", "Kiska paisa baaki hai?", "Kis customer se paise lene baaki hain?").
      - TOP_SELLING_PRODUCTS: Questions asking which products sold the most units or were top sellers over the last 7 days / this week (e.g., "Which products sold the most?", "What sold the most this week?", "Pichhle 7 din mein kaunsa product sabse zyada bika?", "Sabse zyada bikne wale products kaunse hain?").
      - UNSUPPORTED: Anything outside these five read-only operations (e.g., profit/tax advice, creating/editing records, weather, general chat).
      Language:
      - HINGLISH when the user writes Hindi words in Roman script (e.g., aaj, kitni, bikri, paisa, kiska, baaki, pichhle, kaunsa, sabse, zyada, bika, kaunse, kin, mila, karun, hai).
      - ENGLISH otherwise.
      Respond only with JSON matching the schema.
      """;

  private final ObjectMapper objectMapper;
  private final String apiKey;
  private final String model;
  private final String baseUrl;
  private final Duration requestTimeout;
  private final HttpClient httpClient;

  @Autowired
  public HttpGeminiQuestionClassifier(
      ObjectMapper objectMapper,
      @Value("${bizpilot.gemini.api-key:}") String apiKey,
      @Value("${bizpilot.gemini.model:gemini-2.5-flash}") String model,
      @Value("${bizpilot.gemini.base-url:https://generativelanguage.googleapis.com}")
          String baseUrl) {
    this(objectMapper, apiKey, model, baseUrl, Duration.ofSeconds(10));
  }

  public HttpGeminiQuestionClassifier(
      ObjectMapper objectMapper,
      String apiKey,
      String model,
      String baseUrl,
      Duration requestTimeout) {
    this.objectMapper = objectMapper;
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.model = (model == null || model.isBlank()) ? "gemini-2.5-flash" : model.trim();
    this.baseUrl = trimTrailingSlash(baseUrl);
    this.requestTimeout = requestTimeout;
    this.httpClient =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  }

  @Override
  public GeminiClassification classifyQuestion(String question) {
    if (apiKey.isEmpty()) {
      throw new AssistantProviderUnavailableException(
          "Free-text AI routing is unavailable because GEMINI_API_KEY is not configured on the server. Use the quick questions below.");
    }

    String endpoint = baseUrl + "/v1beta/models/" + model + ":generateContent";
    try {
      String payload = objectMapper.writeValueAsString(buildRequestBody(question));
      HttpRequest httpRequest =
          HttpRequest.newBuilder()
              .uri(URI.create(endpoint))
              .timeout(requestTimeout)
              .header("Content-Type", "application/json")
              .header("x-goog-api-key", apiKey)
              .POST(HttpRequest.BodyPublishers.ofString(payload))
              .build();

      HttpResponse<String> response =
          httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());

      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        throw new AssistantProviderUnavailableException(
            "Ask BizPilot could not reach Gemini right now (status "
                + response.statusCode()
                + "). Try again or use the quick questions below.");
      }

      return parseAndValidateResponse(response.body());
    } catch (AssistantProviderUnavailableException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new AssistantProviderUnavailableException(
          "Ask BizPilot was interrupted while waiting for Gemini. Use the quick questions below.");
    } catch (IOException ex) {
      throw new AssistantProviderUnavailableException(
          "Ask BizPilot could not connect to Gemini right now. Please try again or use the quick questions below.");
    }
  }

  private GeminiClassification parseAndValidateResponse(String body) {
    try {
      JsonNode root = objectMapper.readTree(body);
      JsonNode candidates = root.path("candidates");
      if (!candidates.isArray() || candidates.isEmpty()) {
        throw new AssistantProviderUnavailableException(
            "Gemini returned an empty response. Please try again or use the quick questions below.");
      }
      JsonNode textNode = candidates.get(0).path("content").path("parts").path(0).path("text");
      if (!textNode.isTextual() || textNode.asText().isBlank()) {
        throw new AssistantProviderUnavailableException(
            "Gemini returned an unreadable routing response. Use the quick questions below.");
      }

      JsonNode parsed = objectMapper.readTree(textNode.asText());
      String rawOperation = parsed.path("operation").asText("");
      String rawLanguage = parsed.path("language").asText("");
      if (rawOperation.isBlank() || rawLanguage.isBlank()) {
        throw new AssistantProviderUnavailableException(
            "Gemini returned an incomplete routing response. Use the quick questions below.");
      }

      AssistantOperation operation = AssistantOperation.valueOf(rawOperation);
      AssistantLanguage language = AssistantLanguage.valueOf(rawLanguage);
      return new GeminiClassification(operation, language);
    } catch (AssistantProviderUnavailableException ex) {
      throw ex;
    } catch (IllegalArgumentException | IOException ex) {
      throw new AssistantProviderUnavailableException(
          "Gemini returned an invalid routing schema. Use the quick questions below.");
    }
  }

  private static Map<String, Object> buildRequestBody(String question) {
    Map<String, Object> schema =
        Map.of(
            "type",
            "OBJECT",
            "properties",
            Map.of(
                "operation",
                Map.of(
                    "type",
                    "STRING",
                    "enum",
                    List.of(
                        "TODAY_SALES_AND_COLLECTIONS",
                        "REORDER_STOCK_REVIEW",
                        "OVERDUE_CUSTOMERS",
                        "OUTSTANDING_CUSTOMERS",
                        "TOP_SELLING_PRODUCTS",
                        "UNSUPPORTED")),
                "language",
                Map.of("type", "STRING", "enum", List.of("ENGLISH", "HINGLISH"))),
            "required",
            List.of("operation", "language"));

    return Map.of(
        "systemInstruction",
        Map.of("parts", List.of(Map.of("text", SYSTEM_PROMPT))),
        "contents",
        List.of(Map.of("role", "user", "parts", List.of(Map.of("text", question)))),
        "generationConfig",
        Map.of(
            "temperature",
            0,
            "responseMimeType",
            "application/json",
            "responseSchema",
            schema));
  }

  private static String trimTrailingSlash(String url) {
    if (url == null || url.isBlank()) {
      return "https://generativelanguage.googleapis.com";
    }
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }
}
