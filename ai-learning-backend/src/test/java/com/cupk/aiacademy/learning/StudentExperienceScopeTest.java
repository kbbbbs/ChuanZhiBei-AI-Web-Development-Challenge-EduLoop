package com.cupk.aiacademy.learning;

import com.cupk.aiacademy.common.AuthUtils;
import com.cupk.aiacademy.common.ForbiddenException;
import com.cupk.aiacademy.mapper.ChapterMapper;
import com.cupk.aiacademy.mapper.CourseMapper;
import com.cupk.aiacademy.mapper.LearningProgressMapper;
import com.cupk.aiacademy.mapper.LessonMapper;
import com.cupk.aiacademy.pojo.Chapter;
import com.cupk.aiacademy.pojo.Course;
import com.cupk.aiacademy.pojo.Lesson;
import com.cupk.aiacademy.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StudentExperienceScopeTest {
    private final CourseMapper courses = mock(CourseMapper.class);
    private final ChapterMapper chapters = mock(ChapterMapper.class);
    private final LessonMapper lessons = mock(LessonMapper.class);
    private final LearningProgressMapper progress = mock(LearningProgressMapper.class);
    private final PermissionService permission = mock(PermissionService.class);
    private final LearningContentRepository content = mock(LearningContentRepository.class);
    private final LearningExperienceService service =
            new LearningExperienceService(courses, chapters, lessons, progress, permission, content);

    StudentExperienceScopeTest() {
        var user = new AuthUtils.LoginUser();
        user.setUserId(21);
        user.setRoleCode("student");
        when(permission.currentUser()).thenReturn(user);
        when(permission.isStudent(user)).thenReturn(true);
    }

    @Test void responseIdentifiesTheVerifiedClassAndCourseEvenForLegacyLessons() {
        var course = new Course();
        course.setId(5);
        when(courses.selectById(5)).thenReturn(course);
        when(content.profileFor(course)).thenReturn(new LearningContentRepository.LearningProfile());
        var chapter = new Chapter();
        chapter.setId(4);
        when(chapters.selectList(any())).thenReturn(List.of(chapter));
        var first = new Lesson();
        first.setId(41);
        var second = new Lesson();
        second.setId(42);
        second.setResourceUrl("/files/locked-lesson");
        when(lessons.selectList(any())).thenReturn(List.of(first, second));

        var result = service.courseExperience(5, 7);
        verify(permission).requireStudentLearningClass(7, 5, 21);
        var json = new ObjectMapper().valueToTree(result);
        assertAll(
            () -> assertEquals(5, json.path("courseId").asInt()),
            () -> assertEquals(7, json.path("classId").asInt()),
            () -> assertTrue(result.getPath().getFirst().isUnlocked()),
            () -> assertFalse(result.getPath().get(1).isUnlocked()),
            () -> assertNull(result.getTextbook().getFirst().getLessons().get(1).getResourceUrl())
        );
    }

    @Test void classAccessFailureStopsBeforeLessonsOrProgressAreRead() {
        doThrow(ForbiddenException.class).when(permission).requireStudentLearningClass(8, 5, 21);
        assertThrows(ForbiddenException.class, () -> service.courseExperience(5, 8));
        verifyNoInteractions(courses, chapters, lessons, progress, content);
    }
}
