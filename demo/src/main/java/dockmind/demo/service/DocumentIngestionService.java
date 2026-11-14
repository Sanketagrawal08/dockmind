package dockmind.demo.service;

import dockmind.demo.config.AppProperties;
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

    Logger log=  LoggerFactory.getLogger(DocumentIngestionService.class);

    private final VectorStore vectorStore;
    private final DocumentMetaDataRepo documentMetaDataRepo;


    // list of document jo parse hoke aayenge unko chunks me convert krengi and mapping kregi ki konsa chunk kis documentko belong karta he
    public int ingest(DocumentMetadata savedDocumentMetadata, List<Document> parsedDocs) {

        try{
            savedDocumentMetadata.setStatus(DocumentStatus.PROCESSING);
            savedDocumentMetadata.setTotalPages(parsedDocs.size());

            //tokentextsplitter -> splits text into chunks based on token count (text chunking1)
            TokenTextSplitter tokenTextSplitter= TokenTextSplitter.builder()
                    .withChunkSize(600)
                    .withMinChunkSizeChars(350)
                    .withMinChunkLengthToEmbed(5)
                    .withMaxNumChunks(1000)
                    .withChunkOverlap(100)
                    .build();

            List<Document> chunks = tokenTextSplitter.apply(parsedDocs);

            if(chunks.isEmpty()){
                savedDocumentMetadata.setStatus(DocumentStatus.FAILED);
                savedDocumentMetadata.setErrorMessage("Document appears to be empty or unscannable");
                documentMetaDataRepo.save(savedDocumentMetadata);
                return 0;
            }


            // metadata enrichment on each chunks // things we want to store in pgvector
            List<Document> enrichedChunk = new ArrayList<>();

            for (int i = 0;i < chunks.size();i++) {

                Document chunk = chunks.get(i);

                Map<String , Object> metadata = new HashMap<>(chunk.getMetadata());

                metadata.put("documentId", savedDocumentMetadata.getId().toString());
                metadata.put("fileName", savedDocumentMetadata.getFilename());
                metadata.put("chunkIndex", i);

                Object pageNumber = chunk.getMetadata().get("page_number");
                metadata.put("pageNumber", pageNumber);

                Document enrichedDoc = new Document(chunk.getText(), metadata);
                enrichedChunk.add(enrichedDoc);

               // 3. write chunks and embedding to pg vector
                vectorStore.add(enrichedChunk);

                //4. update doc status;
                savedDocumentMetadata.setStatus(DocumentStatus.INDEXED);
                savedDocumentMetadata.setTotalChunks(enrichedChunk.size());
                savedDocumentMetadata.setErrorMessage(null);
                documentMetaDataRepo.save(savedDocumentMetadata);

                return enrichedChunk.size();
            }

        }catch (Exception ex) {
            savedDocumentMetadata.setStatus(DocumentStatus.FAILED);
            savedDocumentMetadata.setErrorMessage(ex.getMessage());
            documentMetaDataRepo.save(savedDocumentMetadata);
            throw new DocumentProcessingException("Failed to index document: " + ex.getMessage(), ex);
        }
        return 1;
    }
}