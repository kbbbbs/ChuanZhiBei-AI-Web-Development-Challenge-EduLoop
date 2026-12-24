package com.cupk.aiacademy.preparation;

import com.cupk.aiacademy.common.Result;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only suggestion. Only the teacher's subsequent save creates or changes a draft. */
@RestController
public class PreparationSettingsController {
    private final PreparationSettingsService suggestions;

    public PreparationSettingsController(PreparationSettingsService suggestions) {
        this.suggestions = suggestions;
    }

    @PostMapping("/api/preparations/courses/{courseId}/suggest-settings")
    public Result suggest(@PathVariable Integer courseId) {
        return Result.success(suggestions.suggest(courseId));
    }
}
