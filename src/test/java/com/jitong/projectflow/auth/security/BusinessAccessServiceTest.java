package com.jitong.projectflow.auth.security;

import com.jitong.projectflow.bug.entity.BugEntity;
import com.jitong.projectflow.common.error.BusinessException;
import com.jitong.projectflow.daily.entity.DailyReportEntity;
import com.jitong.projectflow.file.entity.FileMetadata;
import com.jitong.projectflow.project.entity.ProjectEntity;
import com.jitong.projectflow.project.mapper.ProjectMapper;
import com.jitong.projectflow.requirement.entity.RequirementEntity;
import com.jitong.projectflow.task.entity.TaskEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BusinessAccessServiceTest {
    @Mock
    ProjectMapper projectMapper;

    @AfterEach
    void clearContext() {
        CurrentUserContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void departmentLeaderCanReadOtherDailyReportsWithoutGlobalOrWriteAccess() {
        authenticate(1001L, "ROLE_LEADER");
        BusinessAccessService access = new BusinessAccessService(projectMapper);
        DailyReportEntity report = new DailyReportEntity();
        report.setReporterId(1002L);
        report.setCreatedBy(1002L);

        assertThat(access.canViewAll()).isFalse();
        assertThat(access.canViewAllDailyReports()).isTrue();
        assertThatCode(() -> access.requireDailyReportRead(report)).doesNotThrowAnyException();
        assertThatThrownBy(() -> access.requireDailyReportManage(report)).isInstanceOf(BusinessException.class);

        authenticate(1001L);
        assertThatThrownBy(() -> access.requireDailyReportRead(report)).isInstanceOf(BusinessException.class);
        authenticate(1001L, "data:view:all");
        assertThat(access.canViewAllDailyReports()).isTrue();
    }

    @Test
    void systemAdminCanManageAnyProject() {
        authenticate(9001L, "ROLE_ADMIN");
        ProjectEntity project = new ProjectEntity();
        project.setManagerId(1001L);
        project.setCreatedBy(1002L);

        assertThatCode(() -> new BusinessAccessService(projectMapper).requireProjectManage(project))
                .doesNotThrowAnyException();
    }

    @Test
    void projectManagerCanManageProject() {
        authenticate(1001L);
        ProjectEntity project = new ProjectEntity();
        project.setManagerId(1001L);

        assertThatCode(() -> new BusinessAccessService(projectMapper).requireProjectManage(project))
                .doesNotThrowAnyException();
    }

    @Test
    void unrelatedUserCannotManageProject() {
        authenticate(3001L);
        ProjectEntity project = new ProjectEntity();
        project.setManagerId(1001L);
        project.setCreatedBy(1002L);

        assertThatThrownBy(() -> new BusinessAccessService(projectMapper).requireProjectManage(project))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无权操作该数据");
    }

    @Test
    void signedInEmployeeCanReadEveryExistingProjectButNotManageIt() {
        authenticate(3001L);
        ProjectEntity project = new ProjectEntity();
        project.setId(10L);
        project.setManagerId(1001L);
        project.setCreatedBy(1002L);
        when(projectMapper.selectCount(org.mockito.ArgumentMatchers.any())).thenReturn(1L);

        BusinessAccessService access = new BusinessAccessService(projectMapper);
        assertThat(access.readableProjectIdsSql()).isEqualTo("SELECT p.id FROM pf_project p WHERE p.deleted = 0");
        assertThat(access.canReadProject(10L)).isTrue();
        assertThatCode(() -> access.requireProjectRead(project)).doesNotThrowAnyException();
        assertThatThrownBy(() -> access.requireProjectManage(project))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void taskAssigneeCanUpdateActualTime() {
        authenticate(2001L);
        TaskEntity task = new TaskEntity();
        task.setAssigneeId(2001L);

        assertThatCode(() -> new BusinessAccessService(projectMapper).requireTaskActualTimeManage(task))
                .doesNotThrowAnyException();
    }

    @Test
    void projectManagerCanManageTask() {
        authenticate(1001L);
        TaskEntity task = new TaskEntity();
        task.setProjectId(10L);
        ProjectEntity project = new ProjectEntity();
        project.setManagerId(1001L);
        when(projectMapper.selectById(10L)).thenReturn(project);

        assertThatCode(() -> new BusinessAccessService(projectMapper).requireTaskManage(task))
                .doesNotThrowAnyException();
    }

    @Test
    void bugAssigneeCanEditBugButCannotCloseIt() {
        authenticate(2001L);
        BugEntity bug = new BugEntity();
        bug.setCreatorId(1001L);
        bug.setAssigneeId(2001L);

        BusinessAccessService service = new BusinessAccessService(projectMapper);
        assertThatCode(() -> service.requireBugEdit(bug)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.requireBugClose(bug))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无权操作该数据");
    }

    @Test
    void fileUploaderCanDeleteFile() {
        authenticate(1001L);
        FileMetadata metadata = new FileMetadata();
        metadata.setUploaderId(1001L);

        assertThatCode(() -> new BusinessAccessService(projectMapper).requireFileDelete(metadata))
                .doesNotThrowAnyException();
    }

    @Test
    void projectManagerCanManageRequirement() {
        authenticate(1001L);
        RequirementEntity requirement = new RequirementEntity();
        requirement.setProjectId(10L);
        ProjectEntity project = new ProjectEntity();
        project.setManagerId(1001L);
        when(projectMapper.selectById(10L)).thenReturn(project);

        assertThatCode(() -> new BusinessAccessService(projectMapper).requireRequirementManage(requirement))
                .doesNotThrowAnyException();
    }

    @Test
    void userMaintenancePermissionDoesNotMakeSystemAdministrator() {
        authenticate(3001L, "system:user:update");
        ProjectEntity project = new ProjectEntity();
        project.setManagerId(1001L);
        assertThatThrownBy(() -> new BusinessAccessService(projectMapper).requireProjectManage(project))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void assignedReviewerCanReviewButCreatorCannotReviewSomeoneElsesAssignment() {
        RequirementEntity requirement = new RequirementEntity();
        requirement.setCreatedBy(1001L);
        requirement.setReviewerId(2001L);
        BusinessAccessService access = new BusinessAccessService(projectMapper);
        authenticate(2001L);
        assertThatCode(() -> access.requireRequirementReview(requirement)).doesNotThrowAnyException();
        authenticate(1001L);
        assertThatThrownBy(() -> access.requireRequirementReview(requirement)).isInstanceOf(BusinessException.class);
    }

    @Test
    void unrelatedUserCannotReadProjectTaskOrRequirement() {
        authenticate(3001L);
        TaskEntity task = new TaskEntity();
        task.setProjectId(10L);
        task.setAssigneeId(2001L);
        RequirementEntity requirement = new RequirementEntity();
        requirement.setProjectId(10L);
        requirement.setCreatedBy(1001L);
        BusinessAccessService access = new BusinessAccessService(projectMapper);
        assertThatThrownBy(() -> access.requireTaskRead(task)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> access.requireRequirementRead(requirement)).isInstanceOf(BusinessException.class);
    }

    @Test
    void projectMemberCanReadTaskAndRequirement() {
        authenticate(3001L);
        when(projectMapper.selectCount(org.mockito.ArgumentMatchers.any())).thenReturn(1L);
        TaskEntity task = new TaskEntity();
        task.setProjectId(10L);
        RequirementEntity requirement = new RequirementEntity();
        requirement.setProjectId(10L);
        BusinessAccessService access = new BusinessAccessService(projectMapper);
        assertThatCode(() -> access.requireTaskRead(task)).doesNotThrowAnyException();
        assertThatCode(() -> access.requireRequirementRead(requirement)).doesNotThrowAnyException();
    }

    private void authenticate(Long userId, String... authorities) {
        CurrentUserContext.set(userId);
        List<SimpleGrantedAuthority> grantedAuthorities = java.util.Arrays.stream(authorities)
                .map(SimpleGrantedAuthority::new)
                .toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, grantedAuthorities));
    }
}
