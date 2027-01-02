package com.zhixu.privacy;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.Revision;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.id;

@RestController
@RequestMapping("/api/v1")
class PrivacyController {
    private final PrivacyService service;

    PrivacyController(PrivacyService service) {
        this.service = service;
    }

    @GetMapping("/me/data-summary")
    PrivacyService.Summary summary(@RequestAttribute(SESSION) Session session) {
        return service.summary(session.owner());
    }

    @PostMapping("/me/deletion-requests")
    @ResponseStatus(HttpStatus.ACCEPTED)
    PrivacyService.Receipt request(@RequestAttribute(SESSION) Session session,
            @RequestHeader("X-Deletion-Receipt") String token, @RequestBody JsonNode body) {
        return service.request(session.owner(), token, body);
    }

    @GetMapping("/deletion-receipts/{receiptId}")
    PrivacyService.Receipt receipt(@PathVariable String receiptId,
            @RequestHeader(name = "X-Deletion-Receipt", required = false) String token,
            jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return service.receipt(receiptId, token);
    }

    @GetMapping("/papers/{id}/deletion-preview")
    ResponseEntity<PrivacyService.Preview> preview(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        var result = service.preview(session.owner(), id(id));
        return ResponseEntity.ok().eTag(Revision.etag(result.revision())).body(result.preview());
    }

    @DeleteMapping("/papers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader("X-Deletion-Confirmation") String confirmation,
            @RequestHeader(name = "If-Match", required = false) String tag) {
        service.delete(session.owner(), id(id), confirmation, tag);
    }
}
