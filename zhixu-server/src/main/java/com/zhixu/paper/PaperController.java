package com.zhixu.paper;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.paper.PaperService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.*;
import static org.springframework.web.bind.annotation.RequestMethod.*;

@RestController
@RequestMapping("/api/v1/papers")
public class PaperController {
    private final PaperService papers;

    PaperController(PaperService papers) {
        this.papers = papers;
    }

    @GetMapping
    PageQuery.Page<Paper> list(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
                               @RequestParam(required = false) Status status, PageQuery page) {
        return papers.list(session.owner(), courseId, status, page);
    }

    @PostMapping
    ResponseEntity<Paper> create(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(papers.create(session.owner(), null, key, body));
    }

    @PostMapping("/{id}/copy")
    ResponseEntity<Paper> copy(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(papers.create(session.owner(), id(id), key, body));
    }

    @GetMapping("/{id}")
    ResponseEntity<Paper> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return response(papers.get(session.owner(), id(id)));
    }

    @RequestMapping(path = "/{id}", method = {PATCH, PUT})
    ResponseEntity<Paper> archive(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag, @RequestBody JsonNode body) {
        return response(papers.archive(session.owner(), id(id), tag, body));
    }

    @GetMapping("/{id}/versions")
    PageQuery.Page<Version> versions(@RequestAttribute(SESSION) Session session, @PathVariable String id, PageQuery page) {
        return papers.versions(session.owner(), id(id), page);
    }

    @GetMapping("/{id}/versions/{versionId}")
    ResponseEntity<Detail> detail(@RequestAttribute(SESSION) Session session, @PathVariable String id,
                                  @PathVariable String versionId) {
        var detail = papers.detail(session.owner(), id(id), id(versionId));
        return tagged(new Tagged<>(detail, detail.version().revision()));
    }

    @GetMapping("/{id}/draft")
    ResponseEntity<Detail> draft(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return tagged(papers.draft(session.owner(), id(id)));
    }

    @PutMapping("/{id}/draft")
    ResponseEntity<Detail> save(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag, @RequestBody JsonNode body) {
        return tagged(papers.save(session.owner(), id(id), tag, body));
    }

    @PostMapping("/{id}/publish")
    ResponseEntity<Version> publish(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag, @RequestHeader("Idempotency-Key") String key) {
        return tagged(papers.publish(session.owner(), id(id), key, tag));
    }

    private static <T> ResponseEntity<T> tagged(Tagged<T> result) {
        return ResponseEntity.ok().eTag(Revision.etag(result.revision())).body(result.body());
    }
}
