package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.common.Result;
import com.cupk.aiacademy.service.PermissionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class R19PreviewController {
    private final PermissionService permissions;
    private final R19SampleCatalog samples;

    public R19PreviewController(PermissionService permissions, R19SampleCatalog samples) {
        this.permissions = permissions;
        this.samples = samples;
    }

    @GetMapping("/learning-content/r19/preview/parameter-experiment")
    public Result previewParameterExperiment() {
        permissions.requireTeacherOrAdmin();
        return Result.success(samples.loadParameterExperiment());
    }

    @GetMapping("/learning-content/r19/preview/spatial-interaction")
    public Result previewSpatialInteraction() {
        permissions.requireTeacherOrAdmin();
        return Result.success(samples.loadSpatialInteraction());
    }

    @GetMapping("/learning-content/r19/preview/relationship-structure")
    public Result previewRelationshipStructure() {
        permissions.requireTeacherOrAdmin();
        return Result.success(samples.loadRelationshipStructure());
    }
}
