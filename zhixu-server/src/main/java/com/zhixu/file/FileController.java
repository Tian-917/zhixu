package com.zhixu.file;

import java.io.IOException;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.ApiError;
import com.zhixu.file.FileService.*;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.id;

@RestController
@RequestMapping("/api/v1/files")
class FileController {
    private final FileService files;
    private final FileCleanup cleanup;

    FileController(FileService files, FileCleanup cleanup) {
        this.files = files;
        this.cleanup = cleanup;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Accepted> upload(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestParam String courseId,
            @RequestParam(required = false) String originalName, @RequestParam MultipartFile file,
            MultipartHttpServletRequest request) throws IOException {
        if (request.getMultiFileMap().size() != 1 || request.getFiles("file").size() != 1
                || request.getParameterValues("courseId").length != 1
                || (originalName != null && request.getParameterValues("originalName").length != 1)) {
            throw ApiError.VALIDATION_ERROR.failure();
        }
        var result = files.upload(session.owner(), id(courseId), key, originalName, file);
        return ResponseEntity.status(result.replay() ? 200 : 202).body(result.value());
    }

    @GetMapping("/current")
    ResponseEntity<Accepted> current(@RequestAttribute(SESSION) Session session) {
        return files.current(session.owner()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @DeleteMapping("/upload")
    ResponseEntity<Void> abort(@RequestAttribute(SESSION) Session session,
                               @RequestHeader("Idempotency-Key") String key) {
        cleanup.cancel(session.owner(), key);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}")
    Metadata metadata(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return files.lookup(session.owner(), id(id)).file();
    }

    @GetMapping("/{id}/content")
    ResponseEntity<InputStreamResource> content(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        var original = files.lookup(session.owner(), id(id));
        boolean pdf = original.file().mediaType().equals("PDF");
        return ResponseEntity.ok().header("Cache-Control", "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Disposition", "attachment; filename=paper." + (pdf ? "pdf" : "docx"))
                .contentType(pdf ? MediaType.APPLICATION_PDF : MediaType.parseMediaType(FileService.DOCX))
                .contentLength(original.file().sizeBytes()).body(new InputStreamResource(files.open(original)));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> remove(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        cleanup.remove(session.owner(), id(id), "DELETED");
        return ResponseEntity.noContent().build();
    }
}
