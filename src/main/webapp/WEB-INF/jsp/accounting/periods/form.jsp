<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261210'/>"/>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="${editing ? 'period.edit' : 'period.new'}"/></h1></div>
<c:set var="returnPath" value="/accounting/config/periods${editing ? '/' : ''}${editing ? period.id() : ''}"/>
<c:url var="cancelUrl" value="${returnPath}"/>
<c:url var="saveUrl" value="${returnPath}${editing ? '/edit' : ''}"/>
<form:form modelAttribute="periodForm" method="post" action="${saveUrl}" cssClass="fcms-form voucher-form" data-resource-form-page="true" data-resource-create="true">
    <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
    <c:choose>
        <c:when test="${editing}"><form:hidden path="version"/></c:when>
        <c:otherwise><form:hidden path="requestKey"/></c:otherwise>
    </c:choose>
    <ui:detailSection label="common.details">
        <div class="voucher-grid">
            <c:forTokens items="name:common.name:text,startsOn:period.startsOn:date,endsOn:period.endsOn:date" delims="," var="definition">
                <c:set var="field" value="${fn:split(definition, ':')}"/>
                <div class="fcms-field">
                    <form:label path="${field[0]}"><spring:message code="${field[1]}"/></form:label>
                    <spring:bind path="periodForm.${field[0]}">
                        <c:choose>
                            <c:when test="${field[2] eq 'text'}"><form:input path="${field[0]}" maxlength="100" required="required" aria-invalid="${status.error}" aria-describedby="${field[0]}.errors"/></c:when>
                            <c:otherwise><form:input path="${field[0]}" type="date" min="0001-01-01" max="9999-12-31" required="required" aria-invalid="${status.error}" aria-describedby="${field[0]}.errors"/></c:otherwise>
                        </c:choose>
                    </spring:bind>
                    <form:errors path="${field[0]}" id="${field[0]}.errors" cssClass="fcms-error" element="div"/>
                </div>
            </c:forTokens>
        </div>
    </ui:detailSection>
    <form:errors path="" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
    <form:errors path="${editing ? 'version' : 'requestKey'}" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
    <div class="fcms-form-actions">
        <a class="app-btn btn-neutral" href="${cancelUrl}"><spring:message code="common.cancel"/></a>
        <button class="app-btn btn-launch" type="submit"><spring:message code="period.saveDraft"/></button>
    </div>
</form:form>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
