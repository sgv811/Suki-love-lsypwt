package com.suki.server.module.admin.controller;

import com.suki.server.module.admin.service.impl.AdminDiaryService;
import com.suki.server.module.sukilog.service.impl.TimelineService;
import com.suki.server.common.util.Validators;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/diary")
@RequiredArgsConstructor
public class AdminDiaryController
{
    private final AdminDiaryService diary;
    private final TimelineService timeline;

    @GetMapping("/timeline")
    public ResponseEntity<TimelineService.Timeline> timeline(@RequestParam long coupleId)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(timeline.settings(coupleId));
    }

    @GetMapping("/calendar")
    public ResponseEntity<List<AdminDiaryService.CalendarDay>> calendar(@RequestParam long coupleId, @RequestParam String month)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(diary.calendar(coupleId, Validators.month(month)));
    }

    @GetMapping("/day")
    public ResponseEntity<DiaryDay> day(@RequestParam long coupleId, @RequestParam String date)
    {
        var day = Validators.date(date);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new DiaryDay(timeline.day(coupleId, day), diary.day(coupleId, day), diary.members(coupleId)));
    }

    @GetMapping("/month")
    public ResponseEntity<List<AdminDiaryService.DiaryEntry>> month(
            @RequestParam long coupleId, @RequestParam String month)
    {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(diary.month(coupleId, month));
    }

    public record DiaryDay(TimelineService.Day timeline, List<AdminDiaryService.DiaryEntry> legacy,
                           List<AdminDiaryService.DiaryMember> members) {}
}
