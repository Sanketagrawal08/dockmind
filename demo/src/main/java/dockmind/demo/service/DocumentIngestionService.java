
package dockmind.demo.service;

import dockmind.demo.entity.DocumentMetadata;
import dockmind.demo.entity.DocumentStatus;
import dockmind.demo.exception.DocumentProcessingException;
import dockmind.demo.repository.DocumentMetaDataRepo;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@RequiredArgsConstructor
public class DocumentIngestionService {

    private static final Logger log =
            LoggerFactory.getLogger(DocumentIngestionService.class);

    private final VectorStore vectorStore;
    private final DocumentMetaDataRepo documentMetaDataRepo;

    public int ingest(DocumentMetadata savedDocumentMetadata,
                      List<Document> parsedDocs) {

        try {
            savedDocumentMetadata.setStatus(DocumentStatus.PROCESSING);
            savedDocumentMetadata.setTotalPages(parsedDocs.size());
            documentMetaDataRepo.save(savedDocumentMetadata);

            // Step 1: Split parsed documents into chunks
            TokenTextSplitter tokenTextSplitter =
                    TokenTextSplitter.builder()
                            .withChunkSize(600)
                            .withMinChunkSizeChars(350)
                            .withMinChunkLengthToEmbed(5)
                            .withMaxNumChunks(1000)
                            .build();

            List<Document> chunks =
                    tokenTextSplitter.apply(parsedDocs);

            // Step 2: Handle empty documents
            if (chunks.isEmpty()) {
                savedDocumentMetadata.setStatus(DocumentStatus.FAILED);
                savedDocumentMetadata.setErrorMessage(
                        "Document appears to be empty or unscannable");

                documentMetaDataRepo.save(savedDocumentMetadata);
                return 0;
            }

            // Step 3: Enrich chunks with metadata
            List<Document> enrichedChunks = new ArrayList<>();

            for (int i = 0; i < chunks.size(); i++) {

                Document chunk = chunks.get(i);

                Map<String, Object> metadata =
                        new HashMap<>(chunk.getMetadata());

                metadata.put("documentId",
                        savedDocumentMetadata.getId().toString());

                metadata.put("fileName",
                        savedDocumentMetadata.getFilename());

                metadata.put("chunkIndex", i);

                Object pageNumber =
                        chunk.getMetadata().get("page_number");

                metadata.put("pageNumber", pageNumber);

                Document enrichedDoc =
                        new Document(chunk.getText(), metadata);

                enrichedChunks.add(enrichedDoc);
            }

            // Step 4: Store all chunks in PGVector
            vectorStore.add(enrichedChunks);

            // Step 5: Update document status
            savedDocumentMetadata.setStatus(DocumentStatus.INDEXED);
            savedDocumentMetadata.setTotalChunks(enrichedChunks.size());
            savedDocumentMetadata.setErrorMessage(null);

            documentMetaDataRepo.save(savedDocumentMetadata);

            log.info("Document indexed successfully with {} chunks",
                    enrichedChunks.size());

            return enrichedChunks.size();

        } catch (Exception ex) {

            log.error("Document ingestion failed", ex);

            savedDocumentMetadata.setStatus(DocumentStatus.FAILED);
            savedDocumentMetadata.setErrorMessage(ex.getMessage());

            documentMetaDataRepo.save(savedDocumentMetadata);

            throw new DocumentProcessingException(
                    "Failed to index document: " + ex.getMessage(), ex);
        }
    }
}
