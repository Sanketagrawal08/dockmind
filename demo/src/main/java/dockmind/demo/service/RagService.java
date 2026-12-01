package dockmind.demo.service;

import dockmind.demo.dto.ChatRequestDto;
import dockmind.demo.dto.ChatResponseDto;
import dockmind.demo.dto.CitationDto;
import dockmind.demo.dto.SearchRequestDto;
import dockmind.demo.dto.SearchResultDto;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final VectorStore vectorStore;
    private final ChatClient chatClient;

    public ChatResponseDto askQuestion(ChatRequestDto dto) {
        long startTime = System.currentTimeMillis();

        String conversationId = dto.getConversationId() != null
                ? dto.getConversationId()
                : UUID.randomUUID().toString();

        List<Document> similarDocuments = retrieveRelevantDocuments(
                dto.getQuestion(),
                dto.getDocumentId(),
                dto.getTopK(),
                dto.getMinSimilarity());

        List<CitationDto> citationDtos = similarDocuments.stream()
                .map(this::mapToCitation)
                .toList();

        String prompt = buildPrompt(dto.getQuestion(), buildContextString(similarDocuments));

        String answer = chatClient.prompt()
                .user(prompt)
                .call()
                .content();

        return ChatResponseDto.builder()
                .answer(answer)
                .conversationId(conversationId)
                .citation(citationDtos)
                .responseTimeMS(System.currentTimeMillis() - startTime)
                .build();
    }

    public SearchResultDto searchSimilarChunk(SearchRequestDto dto) {
        List<CitationDto> citations = retrieveRelevantDocuments(
                dto.getQuery(), dto.getDocumentId(), null, null)
                .stream()
                .map(this::mapToCitation)
                .toList();

        return SearchResultDto.builder()
                .matches(citations)
                .build();
    }

    private String buildContextString(List<Document> documents) {
        StringBuilder context = new StringBuilder();

        for (Document doc : documents) {
            context.append("Source: ")
                    .append(doc.getMetadata().get("fileName"))
                    .append("\n")
                    .append(doc.getText())
                    .append("\n\n");
        }

        return context.toString();
    }

    private String buildPrompt(String question, String contextText) {
        if (contextText != null && !contextText.isBlank()) {
            return String.format("""
                    Document Context:
                    ---------------------
                    %s
                    ---------------------
                    User Message / Question: %s
                    Instructions:
                    - If the user's question relates to the document context above, prioritize answering using that context and reference key sections.
                    - If the user is asking a general question, greeting, or discussing topics beyond the document context, respond helpfully and conversationally using your general knowledge while weaving in relevant document context if applicable.
                    """, contextText, question);
        } else {
            return String.format("""
                    User Message / Question:
                    %s
                    Instructions:
                    - Respond helpfully, accurately, and conversationally to the user's message using your broad knowledge base.
                    """, question);
        }
    }

    private CitationDto mapToCitation(Document document) {
        Map<String, Object> meta = document.getMetadata();

        Object documentId = meta.get("documentId");
        Object fileName = meta.get("fileName");
        Object chunkIndex = meta.get("chunkIndex");
        Object page = meta.get("pageNumber");
        Object distance = meta.get("distance");

        return CitationDto.builder()
                .documentId(documentId != null ? UUID.fromString(documentId.toString()) : null)
                .fileName(fileName != null ? fileName.toString() : null)
                .chunkIndex(chunkIndex instanceof Number n ? n.intValue() : null)
                .pageNumber(page instanceof Number n ? n.intValue() : null)
                .snippet(document.getText())
                .similarityScore(distance instanceof Number n ? 1.0 - n.doubleValue() : 0.0)
                .build();
    }

    private List<Document> retrieveRelevantDocuments(String query, UUID documentId,
                                                     Integer topK, Double minSimilarity) {
        int effectiveTopK = (topK != null && topK > 0) ? topK : 5;
        double effectiveSimilarity = (minSimilarity != null) ? minSimilarity : 0.0;

        // documentId diya hai to zyada chunks lao, phir Java me filter karenge
        int fetchSize = (documentId != null) ? 500 : effectiveTopK;

        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(fetchSize)
                .similarityThreshold(effectiveSimilarity)
                .build();

        try {
            List<Document> results = vectorStore.similaritySearch(request);
            log.info("Vector search returned {} raw results", results.size());

            if (documentId == null) {
                return results;
            }

            return results.stream()
                    .filter(d -> documentId.toString().equals(
                            String.valueOf(d.getMetadata().get("documentId"))))
                    .limit(effectiveTopK)
                    .toList();
        } catch (Exception e) {
            log.error("Vector search failed", e);
            throw new RuntimeException("Vector search failed: " + e.getMessage(), e);
        }
    }
}