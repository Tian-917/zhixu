package com.zhixu.file;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.file.FileService.Job;
import org.springframework.web.bind.annotation.*;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.id;

@RestController
@RequestMapping("/api/v1/parse-jobs")
class JobController {
    private final JobService jobs;

    JobController(JobService jobs) { this.jobs = jobs; }

    @GetMapping
    PageQuery.Page<Job> list(@RequestAttribute(SESSION) Session session,
                             @RequestParam(required = false) JobService.Status status, PageQuery page) {
        return jobs.list(session.owner(), status, page);
    }

    @GetMapping("/{id}")
    Job get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return jobs.get(session.owner(), id(id));
    }

    @PostMapping("/{id}/retry")
    Job retry(@RequestAttribute(SESSION) Session session, @PathVariable String id,
              @RequestHeader("Idempotency-Key") String key) {
        return jobs.retry(session.owner(), id(id), key);
    }

    @PostMapping("/{id}/cancel")
    Job cancel(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return jobs.cancel(session.owner(), id(id));
    }
}
