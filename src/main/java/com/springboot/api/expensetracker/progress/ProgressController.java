package com.springboot.api.expensetracker.progress;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class ProgressController {

    private final ProgressService progress;

    public ProgressController(ProgressService progress) {
        this.progress = progress;
    }

    /** % saved this month, streak, level and badges. */
    @GetMapping("/progress")
    public ProgressResponse progress(Authentication auth) {
        return progress.progress(auth.getName());
    }

    @GetMapping("/goals")
    public List<GoalResponse> goals(Authentication auth) {
        return progress.goals(auth.getName());
    }

    @PostMapping("/goals")
    @ResponseStatus(HttpStatus.CREATED)
    public GoalResponse create(@Valid @RequestBody GoalRequest request, Authentication auth) {
        return progress.create(request, auth.getName());
    }

    @PutMapping("/goals/{id}")
    public GoalResponse update(@PathVariable Long id, @Valid @RequestBody GoalRequest request, Authentication auth) {
        return progress.update(id, request, auth.getName());
    }

    @DeleteMapping("/goals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, Authentication auth) {
        progress.delete(id, auth.getName());
    }
}
