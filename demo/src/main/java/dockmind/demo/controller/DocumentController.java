package dockmind.demo.controller;

import dockmind.demo.dto.ApiResponse;
import dockmind.demo.dto.DocumentResponseDto;
import dockmind.demo.service.DocumentMetaDataService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentMetaDataService documentService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<DocumentResponseDto>> uploadDocument(
            @RequestParam("file") MultipartFile file) {

        DocumentResponseDto documentResponseDto = documentService.uploadAndProcess(file);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.<DocumentResponseDto>builder()
                        .success(true)
                        .message("Document uploaded and indexed successfully")
                        .data(documentResponseDto)
                        .localDateTime(LocalDateTime.now())
                        .build());
    }

    // api to upload multiple docs
    @PostMapping(value = "/upload-multiple", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<List<DocumentResponseDto>>> uploadMultiple(
            @RequestParam("files") List<MultipartFile> files) {

        List<DocumentResponseDto> responseDtos = documentService.uploadMultipleDocuments(files);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.<List<DocumentResponseDto>>builder()
                        .success(true)
                        .message("Documents uploaded successfully")
                        .data(responseDtos)
                        .localDateTime(LocalDateTime.now())
                        .build());
    }
}