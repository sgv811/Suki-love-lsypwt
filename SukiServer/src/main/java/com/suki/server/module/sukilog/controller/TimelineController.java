package com.suki.server.module.sukilog.controller;

import com.suki.server.common.util.Validators;
import com.suki.server.common.api.Responses;
import com.suki.server.config.OpenApiConfig;
import com.suki.server.module.identity.facade.AuthFacade;
import com.suki.server.module.sukilog.service.impl.TimelineService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v2/sukilog")
@RequiredArgsConstructor
@SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME)
public class TimelineController
{
    private final TimelineService timeline;
    private final AuthFacade auth;

    @GetMapping("/check-ins")
    public ResponseEntity<TimelineService.CheckIns> checkIns(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token)
    {
        var context = auth.requireCouple(token);
        return Responses.ok(timeline.checkIns(context.coupleId(), context.userId()));
    }

    @GetMapping("/timeline")
    public ResponseEntity<TimelineService.Timeline> timeline(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token)
    {
        return Responses.ok(timeline.settings(auth.requireCouple(token).coupleId()));
    }

    @PutMapping("/timeline")
    public ResponseEntity<TimelineService.Timeline> schedule(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @RequestBody Schedule request)
    {
        var context = auth.requireCouple(token);
        return Responses.ok(timeline.schedule(context.coupleId(), context.userId(), request.mode()));
    }

    @GetMapping("/days/{date}")
    public ResponseEntity<TimelineService.Day> day(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token, @PathVariable String date)
    {
        return Responses.ok(timeline.day(auth.requireCouple(token).coupleId(), Validators.date(date)));
    }

    @GetMapping("/calendar")
    public ResponseEntity<List<TimelineService.Marker>> month(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token,
            @RequestParam String month)
    {
        return Responses.ok(timeline.calendar(auth.requireCouple(token).coupleId(), Validators.month(month)));
    }

    @PutMapping("/days/{date}/slots/{slot}/me")
    public ResponseEntity<TimelineService.Entry> publish(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token, @PathVariable String date,
            @PathVariable int slot, @RequestBody TimelineService.Save request)
    {
        var context = auth.requireCouple(token);
        return Responses.ok(timeline.publish(context.coupleId(), context.userId(), Validators.date(date), slot, request));
    }

    @PutMapping("/days/{date}/slots/{slot}/me/mood")
    public ResponseEntity<TimelineService.Day> editMood(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token, @PathVariable String date,
            @PathVariable int slot, @RequestBody TimelineService.EditMood request)
    {
        var context = auth.requireCouple(token);
        return Responses.ok(timeline.editMood(context.coupleId(), context.userId(), Validators.date(date), slot, request));
    }

    @DeleteMapping("/days/{date}/slots/{slot}/me")
    public ResponseEntity<TimelineService.Day> delete(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String token, @PathVariable String date,
            @PathVariable int slot, @RequestParam String mediaId, @RequestParam long revision)
    {
        var context = auth.requireCouple(token);
        return Responses.ok(timeline.delete(context.coupleId(), context.userId(), Validators.date(date), slot, mediaId, revision));
    }

    public record Schedule(TimelineService.Mode mode) {}
}
