package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.assistant.AssistantProviderUnavailableException;
import com.bizpilot.assistant.GeminiClassification;
import com.bizpilot.assistant.HttpGeminiQuestionClassifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class HttpGeminiQuestionClassifierTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void missingApiKeyFailsCleanly() {
    HttpGeminiQuestionClassifier classifier =
        new HttpGeminiQuestionClassifier(
            objectMapper, "", "gemini-2.5-flash", "http://127.0.0.1:9", Duration.ofSeconds(2));

    assertThatThrownBy(() -> classifier.classifyQuestion("Aaj kitni bikri hui?"))
        .isInstanceOf(AssistantProviderUnavailableException.class)
        .hasMessageContaining("GEMINI_API_KEY");
  }

  @Test
  void validStructuredResponseParsesOperationLanguageAndSendsHeaderKeyOnly() throws Exception {
    AtomicReference<String> receivedApiKeyHeader = new AtomicReference<>();
    AtomicReference<String> receivedBody = new AtomicReference<>();

    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1beta/models/gemini-test:generateContent",
        exchange -> {
          receivedApiKeyHeader.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
          receivedBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          String bodyText = receivedBody.get();
          String userText =
              objectMapper
                  .readTree(bodyText)
                  .path("contents")
                  .path(0)
                  .path("parts")
                  .path(0)
                  .path("text")
                  .asText("");
          String op = "TODAY_SALES_AND_COLLECTIONS";
          if (userText.contains("Kiska paisa baaki hai?")) {
            op = "OUTSTANDING_CUSTOMERS";
          } else if (userText.contains("What sold the most this week?")) {
            op = "TOP_SELLING_PRODUCTS";
          }
          String responseJson =
              """
              {
                "candidates": [
                  {
                    "content": {
                      "parts": [
                        {
                          "text": "{\\"operation\\": \\"%s\\", \\"language\\": \\"HINGLISH\\"}"
                        }
                      ]
                    }
                  }
                ]
              }
              """
                  .formatted(op);
          byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
          }
        });
    server.start();

    try {
      String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
      HttpGeminiQuestionClassifier classifier =
          new HttpGeminiQuestionClassifier(
              objectMapper, "test-secret-key", "gemini-test", baseUrl, Duration.ofSeconds(3));

      GeminiClassification result =
          classifier.classifyQuestion("Aaj kitni bikri hui aur kitna paisa mila?");

      assertThat(result.operation()).isEqualTo(AssistantOperation.TODAY_SALES_AND_COLLECTIONS);
      assertThat(result.language()).isEqualTo(AssistantLanguage.HINGLISH);
      assertThat(receivedApiKeyHeader.get()).isEqualTo("test-secret-key");
      assertThat(receivedBody.get()).contains("Aaj kitni bikri hui aur kitna paisa mila?");
      assertThat(receivedBody.get()).contains("OUTSTANDING_CUSTOMERS");
      assertThat(receivedBody.get()).contains("Who has an outstanding balance?");
      assertThat(receivedBody.get()).contains("Kiski payment late hai?");
      assertThat(receivedBody.get()).contains("Which payments are overdue?");
      assertThat(receivedBody.get()).contains("TOP_SELLING_PRODUCTS");
      assertThat(receivedBody.get())
          .contains("Pichhle 7 din mein kaunsa product sabse zyada bika?");
      assertThat(receivedBody.get()).contains("What sold the most this week?");

      GeminiClassification outstandingResult =
          classifier.classifyQuestion("Kiska paisa baaki hai?");
      assertThat(outstandingResult.operation())
          .isEqualTo(AssistantOperation.OUTSTANDING_CUSTOMERS);
      assertThat(outstandingResult.language()).isEqualTo(AssistantLanguage.HINGLISH);

      GeminiClassification topSellingResult =
          classifier.classifyQuestion("What sold the most this week?");
      assertThat(topSellingResult.operation()).isEqualTo(AssistantOperation.TOP_SELLING_PRODUCTS);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void upstreamFailureOrInvalidSchemaThrowsProviderUnavailable() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1beta/models/gemini-bad-json:generateContent",
        exchange -> {
          String badPayload =
              """
              {"candidates":[{"content":{"parts":[{"text":"{\\"operation\\":\\"UNKNOWN_OP\\"}"}]}}]}
              """;
          byte[] bytes = badPayload.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
          }
        });
    server.createContext(
        "/v1beta/models/gemini-500:generateContent",
        exchange -> {
          byte[] bytes = "{\"error\":\"boom\"}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(502, bytes.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
          }
        });
    server.start();

    try {
      String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
      HttpGeminiQuestionClassifier badJsonClassifier =
          new HttpGeminiQuestionClassifier(
              objectMapper, "k", "gemini-bad-json", baseUrl, Duration.ofSeconds(3));
      HttpGeminiQuestionClassifier errorStatusClassifier =
          new HttpGeminiQuestionClassifier(
              objectMapper, "k", "gemini-500", baseUrl, Duration.ofSeconds(3));

      assertThatThrownBy(() -> badJsonClassifier.classifyQuestion("Hello"))
          .isInstanceOf(AssistantProviderUnavailableException.class);
      assertThatThrownBy(() -> errorStatusClassifier.classifyQuestion("Hello"))
          .isInstanceOf(AssistantProviderUnavailableException.class);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void unreachableHostFailsWithProviderUnavailable() throws IOException {
    // Bind and close an ephemeral port so connect fails immediately.
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int closedPort = server.getAddress().getPort();
    server.stop(0);

    HttpGeminiQuestionClassifier classifier =
        new HttpGeminiQuestionClassifier(
            objectMapper,
            "k",
            "gemini-test",
            "http://127.0.0.1:" + closedPort,
            Duration.ofSeconds(2));

    assertThatThrownBy(() -> classifier.classifyQuestion("Hello"))
        .isInstanceOf(AssistantProviderUnavailableException.class);
  }
}
