<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<spring:message code="client.accounts.detail" var="detailHeading"/>
<c:set var="breadcrumbCurrentText" value="${detailHeading} #${mapping.id()}"/>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="resource-detail">
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261119-client-accounts'/>">
<div class="config-details-workspace">
<ui:detailHeader title="${breadcrumbCurrentText}"></ui:detailHeader>
<ui:detailSection label="detail.summary">
<dl class="detail-facts">
<div><dt><spring:message code="client.category"/></dt><dd><spring:message code="${categoryLabels[clientAccountCategory]}"/></dd></div>
<div><dt><spring:message code="client.accounts.field"/></dt><dd><spring:message code="client.accounts.field.${mapping.field()}" text="${mapping.field()}"/></dd></div>
<div><dt><spring:message code="config.transaction"/></dt><dd><c:choose><c:when test="${transactionsAllowed}"><a class="resource-table-id-link" href="<c:url value='/accounting/config/transactions/${mapping.transactionId()}'/>"><c:out value="${mapping.transaction()}"/></a></c:when><c:otherwise><c:out value="${mapping.transaction()}"/></c:otherwise></c:choose></dd></div>
<div><dt><spring:message code="common.status"/></dt><dd><ui:detailStatus state="${mapping.state()}"/></dd></div>
<div><dt><spring:message code="gl.mapping.debitAccount"/></dt><dd><c:choose><c:when test="${empty mapping.debit()}"><spring:message code="common.notAvailable"/></c:when><c:otherwise><c:out value="${mapping.debit()}"/></c:otherwise></c:choose></dd></div><div><dt><spring:message code="gl.mapping.creditAccount"/></dt><dd><c:choose><c:when test="${empty mapping.credit()}"><spring:message code="common.notAvailable"/></c:when><c:otherwise><c:out value="${mapping.credit()}"/></c:otherwise></c:choose></dd></div>
<div><dt><spring:message code="gl.maker"/></dt><dd><c:out value="${mapping.maker()}"/></dd></div><div><dt><spring:message code="gl.mapping.createdAt"/></dt><dd><c:out value="${appTime:display(mapping.createdAt())}"/></dd></div>
<div><dt><spring:message code="common.reason"/></dt><dd><c:out value="${mapping.reason()}"/></dd></div>
<c:if test="${not empty mapping.reviewedAt()}"><div><dt><spring:message code="gl.checker"/></dt><dd><c:out value="${mapping.checker()}"/></dd></div><div><dt><spring:message code="gl.review"/></dt><dd><c:out value="${mapping.reviewReason()}"/></dd></div></c:if>
</dl>
</ui:detailSection>
<c:if test="${mapping.state()=='PENDING' and permissions.contains('client.accounts.review') and mapping.makerId()!=actorId}">
<c:url var="reviewUrl" value="/accounting/config/transactions/client-finance/${mapping.id()}/actions/approve"/>
<form:form modelAttribute="reviewForm" method="post" action="${reviewUrl}" cssClass="fcms-form" data-resource-form-page="true">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><form:hidden path="version"/>
<section class="erp-resource-section"><h2><spring:message code="gl.review"/></h2><div class="fcms-section-body"><div class="fcms-field"><form:label path="reason"><spring:message code="common.reason"/></form:label><spring:bind path="reviewForm.reason"><form:textarea path="reason" rows="3" maxlength="500" required="required" aria-invalid="${status.error}" aria-describedby="reason.errors"/></spring:bind><form:errors path="reason" id="reason.errors" cssClass="fcms-error" element="div"/></div></div></section>
<form:errors path="" cssClass="fcms-alert" element="div" role="alert"/>
<div class="fcms-form-actions"><button class="app-btn btn-neutral" type="submit" formaction="<c:url value='/accounting/config/transactions/client-finance/${mapping.id()}/actions/reject'/>"><spring:message code="common.reject"/></button><button class="app-btn btn-launch" type="submit"><spring:message code="common.approve"/></button></div></form:form>
</c:if>
<c:if test="${mapping.state()!='PENDING' or not permissions.contains('client.accounts.review') or mapping.makerId()==actorId}"><spring:hasBindErrors name="reviewForm"><div class="fcms-alert" role="alert" tabindex="-1"><c:forEach items="${errors.globalErrors}" var="error"><spring:message message="${error}"/></c:forEach></div><section class="erp-resource-section"><h2><spring:message code="gl.review"/></h2><div class="fcms-section-body"><div class="fcms-field"><label for="unappliedReason"><spring:message code="gl.mapping.unappliedReason"/></label><textarea id="unappliedReason" rows="3" readonly><c:out value="${reviewForm.reason}"/></textarea></div></div></section></spring:hasBindErrors></c:if>
</div>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
