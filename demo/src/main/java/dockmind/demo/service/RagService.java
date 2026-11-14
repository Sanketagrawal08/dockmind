package dockmind.demo.service;

import dockmind.demo.config.AppProperties;
import dockmind.demo.dto.*;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RagService {
    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    private final VectorStore vectorStore;
    private final AppProperties appProperties;
    private final ChatClient chatClient;

    public ChatResponseDto askQuestion(ChatRequestDto chatRequestDto) {
        long startTime = System.currentTimeMillis();

        String conversationId = chatRequestDto.getConversationId() != null ? chatRequestDto.getConversationId() : UUID.randomUUID().toString();

        List<Document> similarDocuments = this.retriveRelevantDocuments(chatRequestDto.getQuestion() , chatRequestDto.getDocumentId(), chatRequestDto.getTopK(), chatRequestDto.getMinSimilarity());

        List<CitationDto> citationDtos = similarDocuments.stream().map(this::mapToCitation).toList();

        String contextText = buildContextString(similarDocuments);

        String prompt = buildPrompt(chatRequestDto.getQuestion(), contextText);

        String answer  = this.chatClient.prompt()
                .user(prompt).call().content();

        long responseTime = System.currentTimeMillis() - startTime;

        return ChatResponseDto.builder().answer(answer).conversationId(chatRequestDto.getConversationId() != null ? chatRequestDto.getConversationId() : UUID.randomUUID().toString()).citation(citationDtos).responseTimeMS(responseTime).build();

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

    private String buildPrompt(String question , String contextText) {
        if (contextText != null && !contextText.isBlank()) {
            return String.format("""
                           Document Context:
                           ---------------------
                           %s
                           ---------------------                                        
                           User Message / Question: %s             
                           Instructions:
                           - If the user's question relates to the document context above, prioritize answering using that context and reference key sections.
                           - If the user is asking a general question, greeting, or discussing topics beyond the document context, respond helpfully and conversationally using your general knowledge while weaving in relevant document context if applicable
                    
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


    public SearchResultDto searchSimilarChunk(SearchRequestDto searchRequestDto){

        List<Document> matchedDocs = retriveRelevantDocuments(
                searchRequestDto.getQuery(),
                searchRequestDto.getDocumentId()
        );

        List<CitationDto> citations = new ArrayList<>();

        for (Document doc : matchedDocs) {
            CitationDto citation = mapToCitation(doc);
            citations.add(citation);
        }

        return List<CitationDto>;
    }

    private CitationDto mapToCitation(Document document) {

        Map<String, Object> meta = document.getMetadata();

        return CitationDto.builder()
                .documentId(UUID.fromString(meta.get("documentId").toString()))
                .fileName((String) meta.get("fileName"))
                .chunkIndex((Integer) meta.get("chunkIndex"))
                .pageNumber((Integer) meta.get("pageNumber"))
                .snippet(document.getText())
                .similarityScore(1.0 - (Double) meta.get("distance"))
                .build();
    }


    private List<Document> retriveRelevantDocuments(String query, UUID documentId) {

        int effectiveTopK = 5;
        double effectiveSimilarity=  0.75;

        //searchrequestbuilder
        SearchRequest.Builder searchRequestBuilder = SearchRequest.builder().
                query(query).
                topK(effectiveTopK).
                similarityThreshold(effectiveSimilarity);


        //filterexpression
        if (documentId != null) {
            FilterExpressionBuilder b = new FilterExpressionBuilder();

            searchRequestBuilder.filterExpression(b.eq("documentId", documentId.toString()).build());
        }

        try {
            List<Document> documents = vectorStore.similaritySearch(searchRequestBuilder.build());
            return documents;
        } catch (Exception e) {
            return Collections.emptyList();
        }

    }

}
