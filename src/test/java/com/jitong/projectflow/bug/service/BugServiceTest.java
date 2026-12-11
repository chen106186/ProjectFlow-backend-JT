package com.jitong.projectflow.bug.service;

import com.jitong.projectflow.auth.security.CurrentUserContext;
import com.jitong.projectflow.auth.security.BusinessAccessService;
import com.jitong.projectflow.bug.domain.BugStatus;
import com.jitong.projectflow.bug.dto.BugAssignRequest;
import com.jitong.projectflow.bug.dto.BugCommentCreateRequest;
import com.jitong.projectflow.bug.dto.BugUpdateRequest;
import com.jitong.projectflow.bug.dto.BugResolveRequest;
import com.jitong.projectflow.bug.dto.BugReopenRequest;
import com.jitong.projectflow.bug.dto.BugQueryRequest;
import com.jitong.projectflow.bug.dto.BugResponse;
import com.jitong.projectflow.bug.dto.BugCreateRequest;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import com.jitong.projectflow.common.error.BusinessException;
import com.jitong.projectflow.common.error.ErrorCode;
import com.jitong.projectflow.common.service.BusinessNumberService;
import com.jitong.projectflow.bug.entity.BugCommentEntity;
import com.jitong.projectflow.bug.entity.BugEntity;
import com.jitong.projectflow.bug.mapper.BugCommentMapper;
import com.jitong.projectflow.bug.mapper.BugMapper;
import com.jitong.projectflow.bug.mapper.BugTaskMapper;
import com.jitong.projectflow.task.mapper.TaskMapper;
import com.jitong.projectflow.project.mapper.ProjectMapper;
import com.jitong.projectflow.project.entity.ProjectEntity;
import com.jitong.projectflow.system.entity.OperationLog;
import com.jitong.projectflow.system.mapper.SystemUserMapper;
import com.jitong.projectflow.system.mapper.OperationLogMapper;
import com.jitong.projectflow.notice.domain.NoticeType;
import com.jitong.projectflow.notice.service.NoticeService;
import com.jitong.projectflow.system.audit.OperationLogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BugServiceTest {
    @Mock
    BugMapper bugMapper;
    @Mock
    BugCommentMapper bugCommentMapper;
    @Mock
    OperationLogService operationLogService;
    @Mock
    NoticeService noticeService;
    @Mock
    BusinessAccessService businessAccessService;
    @Mock SystemUserMapper userMapper;
    @Mock ProjectMapper projectMapper;
    @Mock OperationLogMapper operationLogMapper;
    @Mock BugTaskMapper bugTaskMapper;
    @Mock TaskMapper taskMapper;
    @Mock BusinessNumberService businessNumberService;
    @InjectMocks BugService bugService;

    @AfterEach
    void clearCurrentUser() {
        CurrentUserContext.clear();
    }

    @Test
    void assignChangesAssigneeAndCreatesNotice() {
        CurrentUserContext.set(1001L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BugAssignRequest request = new BugAssignRequest();
        request.setAssigneeId(2002L);
        request.setReason("handoff");

        bugService.assign(10L, request);

        assertThat(bug.getAssigneeId()).isEqualTo(2002L);
        verify(businessAccessService).requireBugEdit(bug);
        verify(bugMapper).updateById(bug);
        verify(noticeService).create(2002L, NoticeType.BUG_ASSIGNED, "未知用户 将缺陷「Login fails」改派给您", "所属项目：未知项目　｜　提交人：未知用户", "Bug", 10L);
        verify(noticeService).create(1001L, NoticeType.BUG_ASSIGNED, "缺陷「Login fails」已转派给 未知用户",
                "所属项目：未知项目　｜　转派人：未知用户", "Bug", 10L);
        verify(operationLogService).record("bug", "Bug", 10L, "ASSIGN", "转派Bug：Login fails，原因：handoff");
    }

    @Test
    void closeSetsStatusClosed() {
        CurrentUserContext.set(1001L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);

        bugService.close(10L);

        assertThat(bug.getStatus()).isEqualTo(BugStatus.CLOSED.name());
        assertThat(bug.getClosedAt()).isNotNull();
        verify(businessAccessService).requireBugClose(bug);
        verify(operationLogService).record("bug", "Bug", 10L, "CLOSE", "Bug状态由待修复变为已关闭：Login fails");
    }

    @Test
    void addCommentPersistsCommentAndCreatesNotice() {
        CurrentUserContext.set(1001L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BugCommentCreateRequest request = new BugCommentCreateRequest();
        request.setContent("please verify");

        bugService.addComment(10L, request);

        ArgumentCaptor<BugCommentEntity> captor = ArgumentCaptor.forClass(BugCommentEntity.class);
        verify(businessAccessService).requireBugEdit(bug);
        verify(bugCommentMapper).insert(captor.capture());
        assertThat(captor.getValue().getBugId()).isEqualTo(10L);
        assertThat(captor.getValue().getUserId()).isEqualTo(1001L);
        assertThat(captor.getValue().getContent()).isEqualTo("please verify");
        verify(noticeService).create(2002L, NoticeType.BUG_COMMENT, "未知用户 在缺陷「Login fails」下发了评论", "所属缺陷：「Login fails」　｜　提交人：未知用户", "Bug", 10L);
    }

    @Test
    void ordinaryUpdateCannotBypassClosePermission() {
        CurrentUserContext.set(2002L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        doThrow(new BusinessException(ErrorCode.FORBIDDEN, "无关闭权限")).when(businessAccessService).requireBugClose(bug);
        BugUpdateRequest request = new BugUpdateRequest();
        request.setStatus("CLOSED");
        assertThatThrownBy(() -> bugService.update(10L, request)).isInstanceOf(BusinessException.class);
        verify(bugMapper, never()).updateById(any(BugEntity.class));
        assertThat(bug.getStatus()).isEqualTo("PENDING_FIX");
    }

    @Test
    void ordinaryUpdateClosingAndReopeningUsesSameStateSideEffects() {
        CurrentUserContext.set(1001L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BugUpdateRequest close = new BugUpdateRequest();
        close.setStatus("CLOSED");
        bugService.update(10L, close);
        assertThat(bug.getClosedAt()).isNotNull();
        BugUpdateRequest reopen = new BugUpdateRequest();
        reopen.setStatus("PENDING_FIX");
        bugService.update(10L, reopen);
        assertThat(bug.getStatus()).isEqualTo("PENDING_FIX");
        assertThat(bug.getClosedAt()).isNull();
        verify(businessAccessService, org.mockito.Mockito.times(2)).requireBugClose(bug);
    }

    @Test
    void ordinaryUpdateToVerificationNotifiesCreator() {
        CurrentUserContext.set(2002L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BugUpdateRequest request = new BugUpdateRequest();
        request.setStatus("PENDING_VERIFY");
        bugService.update(10L, request);
        verify(noticeService).create(1001L, NoticeType.BUG_ASSIGNED,
                "缺陷「Login fails」已提交处理，待您验证", "所属项目：未知项目　｜　处理人：未知用户", "Bug", 10L);
    }

    @Test
    void deferredResolutionKeepsAssigneeAndNotifiesCreator() {
        CurrentUserContext.set(2002L);
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BugResolveRequest request = new BugResolveRequest();
        request.setSolution("DEFERRED");
        request.setResolvedDate(LocalDate.of(2026, 12, 1));

        bugService.resolve(10L, request);

        assertThat(bug.getStatus()).isEqualTo("DEFERRED");
        assertThat(bug.getAssigneeId()).isEqualTo(2002L);
        verify(noticeService).create(1001L, NoticeType.BUG_ASSIGNED,
                "缺陷「Login fails」已标记为延期处理",
                "所属项目：未知项目　｜　预计日期：2026-12-01", "Bug", 10L);
    }

    @Test
    void currentAssigneeCanResolveAndDefaultAssigneeToCreator() {
        BugEntity bug = bug(10L);
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BusinessAccessService access = new BusinessAccessService(projectMapper);
        doAnswer(invocation -> {
            access.requireBugEdit(invocation.getArgument(0));
            return null;
        }).when(businessAccessService).requireBugEdit(bug);
        BugResolveRequest request = new BugResolveRequest();
        request.setSolution("RESOLVED");
        request.setResolvedDate(LocalDate.of(2026, 11, 30));

        CurrentUserContext.set(3003L);
        assertThatThrownBy(() -> bugService.resolve(10L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(bugMapper, never()).updateById(any(BugEntity.class));

        CurrentUserContext.set(2002L);
        bugService.resolve(10L, request);

        assertThat(bug.getStatus()).isEqualTo("PENDING_VERIFY");
        assertThat(bug.getAssigneeId()).isEqualTo(1001L);
        verify(noticeService).create(1001L, NoticeType.BUG_ASSIGNED,
                "缺陷「Login fails」已提交处理，待您验证",
                "所属项目：未知项目　｜　处理人：未知用户", "Bug", 10L);
    }

    @Test
    void reopenDeferredCanReassignWithReason() {
        CurrentUserContext.set(1001L);
        BugEntity bug = bug(10L);
        bug.setStatus("DEFERRED");
        when(bugMapper.selectById(10L)).thenReturn(bug);
        BugReopenRequest request = new BugReopenRequest();
        request.setAssigneeId(3003L);
        request.setReason("本期处理");

        bugService.reopen(10L, request);

        assertThat(bug.getStatus()).isEqualTo("PENDING_FIX");
        assertThat(bug.getAssigneeId()).isEqualTo(3003L);
        verify(businessAccessService).requireBugClose(bug);
        verify(operationLogService).record("bug", "Bug", 10L, "UPDATE_STATUS",
                "Bug状态由已延期重新激活为待修复：Login fails，原因：本期处理");
        verify(noticeService).create(3003L, NoticeType.BUG_ASSIGNED,
                "缺陷「Login fails」已重新激活，待您处理", "所属项目：未知项目，原因：本期处理", "Bug", 10L);
    }

    @Test
    void reopenPendingVerifyWithoutBodyKeepsAssigneeAndRequiresCreatorPermission() {
        CurrentUserContext.set(1001L);
        BugEntity bug = bug(10L);
        bug.setStatus("PENDING_VERIFY");
        when(bugMapper.selectById(10L)).thenReturn(bug);

        bugService.reopen(10L, null);

        assertThat(bug.getStatus()).isEqualTo("PENDING_FIX");
        assertThat(bug.getAssigneeId()).isEqualTo(2002L);
        verify(businessAccessService).requireBugClose(bug);
    }

    @Test
    void assigneeCannotReactivateDeferredBugThroughOrdinaryUpdate() {
        CurrentUserContext.set(2002L);
        BugEntity bug = bug(10L);
        bug.setStatus("DEFERRED");
        when(bugMapper.selectById(10L)).thenReturn(bug);
        doThrow(new BusinessException(ErrorCode.FORBIDDEN, "无激活权限"))
                .when(businessAccessService).requireBugClose(bug);
        BugUpdateRequest request = new BugUpdateRequest();
        request.setStatus("PENDING_FIX");

        assertThatThrownBy(() -> bugService.update(10L, request)).isInstanceOf(BusinessException.class);
        assertThat(bug.getStatus()).isEqualTo("DEFERRED");
        verify(bugMapper, never()).updateById(any(BugEntity.class));
    }

    @Test
    void mineOnlyAddsGroupedOwnerOrAssigneeFilterEvenForViewAllUsers() {
        CurrentUserContext.set(1001L);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), BugEntity.class);
        when(bugMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<BugEntity> query = invocation.getArgument(1);
            String sql = query.getSqlSegment().replaceAll("#\\{[^}]+}", "?");
            assertThat(sql).contains("status = ? AND (creator_id = ? OR assignee_id = ?)");
            assertThat(query.getParamNameValuePairs().values()).contains("PENDING_FIX", 1001L);
            assertThat(query.getParamNameValuePairs().values().stream().filter(value -> Long.valueOf(1001L).equals(value)).count()).isEqualTo(2);
            return new Page<BugEntity>(1, 20, 0);
        });
        BugQueryRequest request = new BugQueryRequest();
        request.setMineOnly(true);
        request.setStatus("PENDING_FIX");
        assertThat(bugService.list(request).records()).isEmpty();
        verify(businessAccessService, never()).readableProjectIdsSql();
    }

    @Test
    void listMarksOnlyPendingBugsWithReopenLogs() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), OperationLog.class);
        BugEntity reopened = bug(10L);
        reopened.setSolution("CANNOT_REPRODUCE");
        reopened.setResolvedDate(LocalDate.of(2026, 12, 1));
        BugEntity pending = bug(11L);
        BugEntity verifying = bug(12L);
        verifying.setStatus(BugStatus.PENDING_VERIFY.name());
        Page<BugEntity> page = new Page<>(1, 20, 3);
        page.setRecords(List.of(reopened, pending, verifying));
        when(bugMapper.selectPage(any(), any())).thenReturn(page);
        when(operationLogMapper.selectList(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<OperationLog> query = invocation.getArgument(0);
            query.getSqlSegment();
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(
                    "Bug", 10L, 11L, "REOPEN", "UPDATE_STATUS", "Bug已关闭状态重新打开为待修复：%",
                    "Bug状态由已关闭重新激活为待修复：%", "Bug状态由待验证重新激活为待修复：%",
                    "Bug状态由已延期重新激活为待修复：%");
            OperationLog log = new OperationLog();
            log.setBusinessId(10L);
            return List.of(log);
        });

        List<BugResponse> records = bugService.list(new BugQueryRequest()).records();

        assertThat(records).extracting(BugResponse::getReopened).containsExactly(true, false, false);
        assertThat(records.getFirst().getStatus()).isEqualTo(BugStatus.PENDING_FIX.name());
        assertThat(records.getFirst().getSolution()).isEqualTo("CANNOT_REPRODUCE");
        assertThat(records.getFirst().getResolvedDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    void listFiltersCreatedTimeByInclusiveCalendarDays() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), BugEntity.class);
        when(bugMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<BugEntity> query = invocation.getArgument(1);
            String sql = query.getSqlSegment().replaceAll("#\\{[^}]+}", "?");
            assertThat(sql).contains("created_at >= ?", "created_at < ?");
            assertThat(query.getParamNameValuePairs().values())
                    .contains(LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0));
            return new Page<BugEntity>(1, 20, 0);
        });
        BugQueryRequest request = new BugQueryRequest();
        request.setCreatedFrom(LocalDate.of(2026, 10, 1));
        request.setCreatedTo(LocalDate.of(2026, 10, 31));

        assertThat(bugService.list(request).records()).isEmpty();
    }

    @Test
    void companyBugListDoesNotApplyProjectMembershipScope() {
        CurrentUserContext.set(1001L);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), BugEntity.class);
        when(bugMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<BugEntity> query = invocation.getArgument(1);
            assertThat(query.getSqlSegment()).doesNotContain("project_id", "creator_id", "assignee_id");
            return new Page<BugEntity>(1, 20, 0);
        });
        bugService.list(new BugQueryRequest());
        verify(businessAccessService, never()).readableProjectIdsSql();
    }

    @Test
    void anyEmployeeCanSelectAProjectAndCreateBug() {
        CurrentUserContext.set(1001L);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ProjectEntity.class);
        ProjectEntity project = new ProjectEntity();
        project.setId(20L);
        project.setName("跨团队项目");
        when(projectMapper.selectList(any())).thenReturn(List.of(project));
        when(projectMapper.selectById(20L)).thenReturn(project);
        assertThat(bugService.projectOptions()).containsExactly(java.util.Map.of("id", 20L, "name", "跨团队项目"));

        when(businessNumberService.nextBugNo()).thenReturn(301L);
        AtomicReference<BugEntity> insertedBug = new AtomicReference<>();
        when(bugMapper.insert(any(BugEntity.class))).thenAnswer(invocation -> {
            BugEntity inserted = invocation.getArgument(0);
            inserted.setId(10L);
            insertedBug.set(inserted);
            return 1;
        });
        when(bugMapper.selectById(10L)).thenAnswer(invocation -> insertedBug.get());
        when(userMapper.selectBatchIds(any())).thenReturn(List.of());
        when(projectMapper.selectBatchIds(any())).thenReturn(List.of(project));
        when(operationLogMapper.selectList(any())).thenReturn(List.of());
        BugCreateRequest request = new BugCreateRequest();
        request.setProjectId(20L);
        request.setTitle("普通员工发现的问题");
        request.setPriority("MEDIUM");
        request.setAssigneeId(1001L);
        request.setDescription("现象");
        request.setReproduceSteps("步骤");

        assertThat(bugService.create(request).getBugNo()).isEqualTo(301L);
        verify(businessAccessService, never()).requireProjectRead(project);
    }

    @Test
    void listRejectsReversedCreatedTimeRange() {
        BugQueryRequest request = new BugQueryRequest();
        request.setCreatedFrom(LocalDate.of(2026, 10, 31));
        request.setCreatedTo(LocalDate.of(2026, 10, 1));

        assertThatThrownBy(() -> bugService.list(request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("创建时间的开始日期不能晚于结束日期");
        verify(bugMapper, never()).selectPage(any(), any());
    }

    private BugEntity bug(Long id) {
        BugEntity bug = new BugEntity();
        bug.setId(id);
        bug.setProjectId(20L);
        bug.setTitle("Login fails");
        bug.setCreatorId(1001L);
        bug.setAssigneeId(2002L);
        bug.setStatus(BugStatus.PENDING_FIX.name());
        return bug;
    }
}
