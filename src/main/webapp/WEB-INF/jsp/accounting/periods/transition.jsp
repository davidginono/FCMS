<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261210'/>"/>
<c:set var="closing" value="${periodAction eq 'close'}"/>
<c:set var="actionLabel" value="${closing ? 'period.close' : 'period.open'}"/>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="${actionLabel}"/></h1></div>
<c:url var="detailUrl" value="/accounting/config/periods/${period.id()}"/>
<form:form modelAttribute="transitionForm" method="post" action="${detailUrl}/${periodAction}" cssClass="fcms-form voucher-form" data-resource-form-page="true" data-resource-create="true">
    <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
    <form:hidden path="version"/>
    <ui:detailSection label="common.details">
        <c:out value="${period.name()}"/>
        <%@ include file="facts.jspf" %>
        <c:if test="${eligible}">
            <p class="fcms-field-hint"><spring:message code="${closing ? 'period.confirmClose' : 'period.confirmOpen'}"/></p>
            <div class="fcms-field">
                <form:label path="reason"><spring:message code="common.reason"/></form:label>
                <spring:bind path="transitionForm.reason"><form:textarea path="reason" rows="3" maxlength="500" required="required" aria-invalid="${status.error}" aria-describedby="reason.errors"/></spring:bind>
                <form:errors path="reason" id="reason.errors" cssClass="fcms-error" element="div"/>
            </div>
        </c:if>
    </ui:detailSection>
    <form:errors path="" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
    <form:errors path="version" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
    <spring:hasBindErrors name="transitionForm"><c:set var="hasTransitionErrors" value="true"/></spring:hasBindErrors>
    <c:if test="${not eligible and not hasTransitionErrors}">
        <div class="fcms-alert" role="alert" tabindex="-1"><spring:message code="${closing and period.state() eq 'OPEN' ? 'period.error.tooEarly' : 'error.stale'}"/></div>
    </c:if>
    <div class="fcms-form-actions">
        <a class="app-btn btn-neutral" href="${detailUrl}"><spring:message code="common.cancel"/></a>
        <c:if test="${eligible}"><button class="app-btn btn-launch" type="submit"><spring:message code="${actionLabel}"/></button></c:if>
    </div>
</form:form>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
