package com.das.ai;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/ai")
class AiController {
    private static final String WRITE = "hasAnyRole('ADMIN','INSTRUCTOR')";
    private final AiJobs jobs;
    private final AiProvider provider;

    AiController(AiJobs jobs,AiProvider provider) {
        this.jobs=jobs;
        this.provider=provider;
    }

    record Input(@Positive long sessionId,@Positive long teamId,@PositiveOrZero long studentKey,
                 @NotBlank @Size(max=32) String itemCode,@NotEmpty @Size(max=10) List<@Positive Long> evidenceIds,
                 boolean externalApproved) {}
    record Review(@Pattern(regexp="REFERENCED|DISMISSED") @NotBlank String decision,
                  @NotBlank @Size(max=2000) String reason) {}

    @GetMapping("/status")
    Map<String,String> status() {
        return Map.of("provider",provider.enabled()?provider.name():"disabled","model",provider.enabled()?provider.model():"");
    }

    @GetMapping("/results")
    List<Map<String,Object>> results(@RequestParam long sessionId,@RequestParam long teamId) {
        return jobs.results(sessionId,teamId);
    }

    @PostMapping("/analyze")
    @PreAuthorize(WRITE)
    Map<String,Object> analyze(@Valid @RequestBody Input input) {
        return Map.of("id",jobs.enqueue(input),"status","PENDING");
    }

    @GetMapping("/jobs")
    List<Map<String,Object>> history(@RequestParam long sessionId,@RequestParam long teamId) {
        return jobs.history(sessionId,teamId);
    }

    @GetMapping("/jobs/{id}")
    Map<String,Object> job(@PathVariable long id) {
        return jobs.find(id);
    }

    @PostMapping("/results/{id}/review")
    @PreAuthorize(WRITE)
    Map<String,Long> review(@PathVariable long id,@Valid @RequestBody Review input) {
        return Map.of("id",jobs.review(id,input));
    }
}
