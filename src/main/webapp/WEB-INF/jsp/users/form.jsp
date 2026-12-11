<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="app-page-header">
<h1 class="app-page-title">
<spring:message code="${formTitle}" />
</h1>
</div>
<div data-form-session-feedback hidden
 data-expired="<spring:message code='users.sessionExpired'/>"
 data-changed="<spring:message code='users.sessionChanged'/>"
 data-forbidden="<spring:message code='users.sessionForbidden'/>"
 data-unavailable="<spring:message code='users.sessionUnavailable'/>">
<div class="fcms-alert" role="alert" tabindex="-1" data-form-session-alert>
<span data-form-session-message></span>
<a href="<c:url value='/login'/>" target="_blank" rel="noopener" data-native-navigation data-form-session-signin hidden><spring:message code="auth.signIn" /></a>
</div>
</div>
<c:url var="saveUrl" value="${formAction}" />
<c:url var="formSessionUrl" value="/admin/users/form-session" />
<form:form modelAttribute="form" method="post" action="${saveUrl}" cssClass="fcms-form admin-user-access-form" data-resource-create="${formAction == '/admin/users'}" data-resource-form-page="true" data-user-permissions="true" data-form-unordered-fields="claims" data-form-session-url="${formSessionUrl}" data-form-session-user="${actorId}">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
<form:hidden path="version" />
<section class="erp-resource-section" aria-labelledby="users-form-section-1">
<h2 id="users-form-section-1">
<spring:message code="common.details" />
</h2><div class="fcms-section-body">
<div class="fcms-field">
<label for="firstName">
<spring:message code="common.firstName" />
</label>
<form:input id="firstName" path="firstName" type="text" required="true" maxlength="100" />
<form:errors path="firstName" cssClass="fcms-error" />
</div>
<div class="fcms-field">
<label for="lastName">
<spring:message code="common.lastName" />
</label>
<form:input id="lastName" path="lastName" type="text" required="true" maxlength="100" />
<form:errors path="lastName" cssClass="fcms-error" />
</div>
<div class="fcms-field">
<label for="email">
<spring:message code="common.email" />
</label>
<form:input id="email" path="email" type="email" required="true" maxlength="100" />
<form:errors path="email" cssClass="fcms-error" />
</div>
<div class="fcms-field">
<label for="roleId">
<spring:message code="common.role" />
</label>
<form:select id="roleId" path="roleId">
<c:forEach items="${roles}" var="option">
<form:option value="${option.id}" data-default-claims="${fn:escapeXml(option.defaults)}">
<c:out value="${option.name}" />
</form:option>
<c:if test="${option.id == form.roleId or (empty form.roleId and option.id == roles[0].id)}">
<c:set var="selectedDefaults" value=" ${option.defaults} " />
</c:if>
</c:forEach>
</form:select>
<form:errors path="roleId" cssClass="fcms-error" />
</div>
<div class="fcms-field">
<label for="statusId">
<spring:message code="common.status" />
</label>
<form:select id="statusId" path="statusId">
<c:forEach items="${statuses}" var="option">
<form:option value="${option.id}">
<c:out value="${option.name}" />
</form:option>
</c:forEach>
</form:select>
<form:errors path="statusId" cssClass="fcms-error" />
</div>
<div class="fcms-field">
<label for="password">
<spring:message code="common.password" />
</label>
<div class="fcms-password-control" data-password-visibility>
<form:password id="password" path="password" autocomplete="new-password" minlength="12" maxlength="72"/>
<ui:passwordToggle inputId="password" />
</div>
<form:errors path="password" cssClass="fcms-error" />
</div>
</div></section>
<input type="hidden" name="_claims" value="on">
<input type="hidden" name="permissionsSubmitted" value="true">
<section id="user-access-claims" class="erp-panel admin-user-edit-panel erp-table-wrap"
         data-resource-table="user-permissions" data-table-pagination-mode="external"
         data-table-page-size="10" data-aws-no-refresh="true" data-access-matrix data-error-scope="claims">
    <div class="app-table-titlebar admin-user-section-header admin-user-section-header--actions">
        <h2><spring:message code="users.permission.title"/> <span class="app-table-count" data-access-count></span></h2>
        <div class="app-table-toolbar admin-user-section-actions">
            <button type="button" class="admin-access-matrix-restore app-btn btn-neutral"
                    data-restore-default-claims data-table-command><spring:message code="users.permission.restore"/></button>
        </div>
    </div>
    <div class="aws-filter-toolbar resource-table-search">
        <label><span class="sr-only"><spring:message code="users.permission.search"/></span>
            <span class="access-matrix-search">
                <svg viewBox="0 0 16 16" aria-hidden="true" focusable="false"><circle cx="6.5" cy="6.5" r="4.5"/><path d="m10 10 4 4"/></svg>
                <input type="search" class="aws-control" data-access-search autocomplete="off"
                       placeholder="<spring:message code='users.permission.search'/>" aria-controls="user-permission-table">
            </span>
        </label>
    </div>
    <div class="erp-table-scroll admin-claims-scroll">
        <table id="user-permission-table" class="erp-table" data-table-sort-mode="none" data-table-sort-reason="editor">
            <thead><tr>
                <th scope="col" data-table-identifier data-access-sort="claim"><spring:message code="users.permission"/></th>
                <c:forEach items="${permissionMatrix.actions()}" var="action">
                    <th scope="col" data-table-column-locked data-access-sort="${fn:escapeXml(action)}">
                        <spring:message code="users.permission.action.${action}" text="${action}"/>
                    </th>
                </c:forEach>
            </tr></thead>
            <tbody>
            <c:forEach items="${permissionMatrix.rows()}" var="row">
                <spring:message code="users.permission.resource.${row.key}" text="${row.key}" var="featureLabel" htmlEscape="false"/>
                <tr data-claim-row data-claim-key="${fn:escapeXml(row.key)}">
                    <th scope="row"><span class="access-matrix-name"><c:out value="${featureLabel}"/></span></th>
                    <c:forEach items="${permissionMatrix.actions()}" var="action">
                        <c:set var="claim" value="${row.value[action]}"/>
                        <td data-claim-action="${fn:escapeXml(action)}"><c:choose><c:when test="${not empty claim}">
                            <c:set var="claimToken" value=" ${claim} "/>
                            <c:set var="inherited" value="${fn:contains(selectedDefaults, claimToken)}"/>
                            <c:set var="checked" value="${form.permissionsSubmitted ? form.claims.contains(claim) : inherited or form.claims.contains(claim)}"/>
                            <spring:message code="users.permission.action.${action}" text="${action}" var="actionLabel" htmlEscape="false"/>
                            <input type="checkbox" name="claims" value="${fn:escapeXml(claim)}" data-role-permission
                                   class="admin-cloud-checkbox" title="${fn:escapeXml(claim)}"
                                   aria-label="<spring:message code='users.permission.allow'/> <c:out value='${featureLabel}'/> — <c:out value='${actionLabel}'/>"
                                   <c:if test="${checked}">checked</c:if>>
                        </c:when><c:otherwise>
                            <span class="access-matrix-unavailable" aria-disabled="true">
                                <span data-resource-status="STOPPED">
                                    <svg viewBox="0 0 16 16" aria-hidden="true" focusable="false"><circle cx="8" cy="8" r="7"/><path d="M5 8H11"/></svg>
                                    <spring:message code="users.permission.unavailable"/>
                                </span>
                            </span>
                        </c:otherwise></c:choose></td>
                    </c:forEach>
                </tr>
            </c:forEach>
            </tbody>
        </table>
    </div>
    <p data-access-empty hidden role="status"><spring:message code="users.permission.empty"/></p>
    <form:errors path="claims" cssClass="fcms-error"/>
</section>
<form:errors path="" element="div" cssClass="fcms-alert" role="alert" />
<form:errors path="version" element="div" cssClass="fcms-alert" role="alert"/><div class="fcms-form-actions">
<a class="app-btn btn-neutral" href="<c:url value='/admin/users' />">
<spring:message code="common.cancel" />
</a>
<button class="app-btn btn-launch" type="submit">
<spring:message code="${formPrimaryAction}" />
</button>
</div>
</form:form>
<script defer src="<c:url value='/js/user-permissions.js?v=20261201-access-matrix' />"></script>
<script defer src="<c:url value='/js/password-visibility.js?v=20261116-password-eye1' />"></script>
<script defer src="<c:url value='/js/user-form-session.js?v=20261117-cloudscape-notices1' />"></script>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
