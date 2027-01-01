package com.zhixu.overview;

import com.zhixu.auth.SessionService.Session;
import org.springframework.web.bind.annotation.*;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.id;

@RestController
@RequestMapping("/api/v1")
public class OverviewController {
    private final OverviewService overview;
    private final StatisticsService statistics;

    OverviewController(OverviewService overview, StatisticsService statistics) {
        this.overview = overview;
        this.statistics = statistics;
    }

    @GetMapping("/home")
    OverviewService.Home home(@RequestAttribute(SESSION) Session session) {
        return overview.home(session.owner());
    }

    @GetMapping("/courses/{courseId}/summary")
    OverviewService.Summary course(@RequestAttribute(SESSION) Session session, @PathVariable String courseId,
                                   @RequestParam(required = false) String examId) {
        return overview.course(session.owner(), id(courseId), examId);
    }

    @GetMapping("/statistics")
    StatisticsService.Statistics statistics(@RequestAttribute(SESSION) Session session,
            @RequestParam(required = false) String courseId, @RequestParam(required = false) String paperId,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return statistics.read(session.owner(), courseId, paperId, from, to);
    }
}
