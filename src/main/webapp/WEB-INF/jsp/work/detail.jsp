<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<c:set var="breadcrumbCurrentText" value="${record.subject()}"/>
<%@ include file="header.jspf" %>
<div class="resource-detail">
<c:if test="${not empty actionError}"><div class="fcms-alert" role="alert"><spring:message code="error.conflict"/></div></c:if><ui:detailHeader title="${breadcrumbCurrentText}">
<c:if test="${commands.prepare()}">
<a class="app-btn btn-neutral" href="<c:url value='${baseUrl}/${record.id()}/edit'/>">
<spring:message code="common.edit" />
</a>
</c:if>
<c:if test="${permissions.contains('task.write') && kind.name()=='TASK' && (record.ownerId()==actorId || permissions.contains('task.manage')) && record.status()=='PLANNED'}">
<form method="post" action="<c:url value='${baseUrl}/${record.id()}/actions/start'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<input type="hidden" name="version" value="${record.version()}">
<button class="app-btn btn-neutral" type="submit">
<spring:message code="work.startAction" />
</button>
</form>
</c:if>
<c:if test="${permissions.contains('task.write') && kind.name()=='TASK' && (record.ownerId()==actorId || permissions.contains('task.manage')) && (record.status()=='PLANNED' || record.status()=='IN_PROGRESS')}">
<form method="post" action="<c:url value='${baseUrl}/${record.id()}/actions/complete'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<input type="hidden" name="version" value="${record.version()}">
<button class="app-btn btn-neutral" type="submit">
<spring:message code="work.complete" />
</button>
</form>
</c:if>
<c:if test="${permissions.contains('task.write') && kind.name()=='TASK' && permissions.contains('task.manage') && (record.status()=='PLANNED' || record.status()=='IN_PROGRESS')}">
<form method="post" action="<c:url value='${baseUrl}/${record.id()}/actions/cancel'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<input type="hidden" name="version" value="${record.version()}">
<button class="app-btn btn-neutral" type="submit">
<spring:message code="work.cancel" />
</button>
</form>
</c:if>
<c:if test="${commands.submit()}">
<form method="post" action="<c:url value='${baseUrl}/${record.id()}/actions/submit'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<input type="hidden" name="version" value="${record.version()}">
<button class="app-btn btn-neutral" type="submit">
<spring:message code="common.submit" />
</button>
</form>
</c:if>
</ui:detailHeader>
<ui:detailSection label="detail.summary">
<dl class="detail-facts">
<div>
<dt>
<spring:message code="common.staff" />
</dt>
<dd>
<c:out value="${record.owner()}" />
</dd>
</div>
<c:if test="${kind.name()!='LEAVE'}"><div>
<dt>
<spring:message code="common.client" />
</dt>
<dd>
<ui:detailValue value="${record.client()}"/>
</dd>
</div></c:if>
<div>
<dt>
<spring:message code="work.start" />
</dt>
<dd>
<c:out value="${appTime:display(record.startAt())}" />
</dd>
</div>
<div>
<dt>
<spring:message code="work.end" />
</dt>
<dd>
<c:out value="${appTime:display(record.endAt())}" />
</dd>
</div>
<div>
<dt>
<spring:message code="${kind.name()=='REPORT' ? 'work.activity' : 'common.description'}" />
</dt>
<dd>
<c:out value="${record.description()}" />
</dd>
</div>
<c:if test="${kind.name()!='LEAVE'}"><div>
<dt>
<spring:message code="work.type" />
</dt>
<dd>
<c:choose><c:when test="${kind.name()=='REPORT' and record.workType()=='GROUP'}"><spring:message code="work.group"/></c:when><c:when test="${kind.name()=='REPORT' and (empty record.workType() or record.workType()=='INDIVIDUAL')}"><spring:message code="work.individual"/></c:when><c:otherwise><ui:detailValue value="${record.workType()}"/></c:otherwise></c:choose>
</dd>
</div></c:if>
<c:if test="${kind.name()=='REPORT'}"><div>
<dt>
<spring:message code="work.outcome" />
</dt>
<dd>
<c:choose><c:when test="${empty record.outcome()}"><spring:message code="gl.presentation.unavailable"/></c:when><c:otherwise><spring:message code="status.${record.outcome()}" text="${record.outcome()}"/></c:otherwise></c:choose>
</dd>
</div></c:if>
<c:if test="${kind.name()=='REPORT'}"><div>
<dt>
<spring:message code="work.explanation" />
</dt>
<dd>
<ui:detailValue value="${record.explanation()}"/>
</dd>
</div></c:if>
<c:if test="${kind.name()=='TASK'}"><div>
<dt>
<spring:message code="work.allowance" />
</dt>
<dd>
<fmt:formatNumber value="${record.allowance()}" minFractionDigits="2" maxFractionDigits="2"/>
</dd>
</div></c:if>
<c:if test="${kind.name()=='TASK'}"><div>
<dt>
<spring:message code="common.amount" />
</dt>
<dd>
<fmt:formatNumber value="${record.amount()}" minFractionDigits="2" maxFractionDigits="2"/>
</dd>
</div></c:if>
<div>
<dt>
<spring:message code="common.status" />
</dt>
<dd>
<ui:detailStatus state="${record.status()}"/>
</dd>
</div>
<div>
<dt>
<spring:message code="common.comment" />
</dt>
<dd>
<ui:detailValue value="${record.reviewComment()}"/>
</dd>
</div>
<c:if test="${not empty participants}">
<div>
<dt>
<spring:message code="work.team" />
</dt>
<dd>
<c:forEach items="${participants}" var="participant">
<div>
<c:out value="${participant}"/>
</div>
</c:forEach>
</dd>
</div>
</c:if>
<div><dt><spring:message code="work.createdBy"/></dt><dd><c:out value="${record.creator()}"/></dd></div>
<div><dt><spring:message code="work.preparedBy"/></dt><dd><c:choose><c:when test="${not empty record.preparer()}"><c:out value="${record.preparer()}"/></c:when><c:otherwise><spring:message code="gl.presentation.unavailable"/></c:otherwise></c:choose></dd></div>
</dl>
</ui:detailSection>

<c:if test="${commands.review()}">
<section class="erp-resource-section" aria-labelledby="work-detail-section-1">
<h2 id="work-detail-section-1">
<spring:message code="work.review" />
</h2><div class="fcms-section-body">
<form method="post" action="<c:url value='${baseUrl}/${record.id()}/actions/approve'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<input type="hidden" name="version" value="${record.version()}">
<div class="fcms-field">
<label for="reviewComment">
<spring:message code="common.comment" />
</label>
<textarea id="reviewComment" name="comment" maxlength="1000" required>
</textarea>
</div>
<div class="fcms-form-actions">
<button class="app-btn btn-neutral" type="submit">
<spring:message code="common.approve" />
</button>
<button class="app-btn btn-neutral" type="submit" formaction="<c:url value='${baseUrl}/${record.id()}/actions/reject'/>">
<spring:message code="common.reject" />
</button>
</div>
</form>
</div></section>
</c:if>
<c:if test="${commands.cancel()}">
<details class="fcms-form-section"><summary><spring:message code="work.withdraw"/></summary>
<form method="post" action="<c:url value='${baseUrl}/${record.id()}/actions/cancel'/>">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<input type="hidden" name="version" value="${record.version()}">
<div class="fcms-field"><label for="withdrawReason"><spring:message code="common.reason"/></label><textarea id="withdrawReason" name="comment" maxlength="1000" required></textarea></div>
<button class="app-btn btn-neutral" type="submit"><spring:message code="work.confirmWithdraw"/></button>
</form></details>
</c:if>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
