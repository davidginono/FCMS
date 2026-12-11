<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261120-client-accounts'/>">
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="client.accounts.propose"/></h1></div>
<div class="voucher-form">
<form method="get" class="voucher-form" action="<c:url value='/accounting/config/transactions/client-finance/new'/>">
<section class="erp-resource-section"><h2><spring:message code="client.accounts.field"/></h2><div class="fcms-section-body">
<div class="voucher-grid"><div class="fcms-field"><label for="mappingCategory"><spring:message code="client.category"/></label><select id="mappingCategory" name="category"><c:forEach items="${clientAccountCategories}" var="category"><option value="${category}" ${category==clientAccountCategory?'selected':''}><spring:message code="${categoryLabels[category]}"/></option></c:forEach></select></div>
<div class="fcms-field"><label for="mappingField"><spring:message code="client.accounts.field"/></label><spring:bind path="mappingForm.field"><select id="mappingField" name="field" aria-invalid="${status.error}" aria-describedby="mappingField.errors"><c:forEach items="${fields}" var="field"><option value="${field.name()}" ${field.name()==mappingForm.field?'selected':''}><spring:message code="${field.label()}"/></option></c:forEach></select><c:if test="${status.error}"><div id="mappingField.errors" class="fcms-error"><c:forEach items="${status.errorMessages}" var="error"><c:out value="${error}"/></c:forEach></div></c:if></spring:bind></div></div>
</div></section><div class="fcms-form-actions"><button class="app-btn btn-neutral" type="submit"><spring:message code="common.apply"/></button></div>
</form>
<c:url var="mappingSaveUrl" value="/accounting/config/transactions/client-finance"/>
<form:form modelAttribute="mappingForm" method="post" action="${mappingSaveUrl}" cssClass="fcms-form voucher-form" data-resource-form-page="true">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><form:hidden path="category"/><form:hidden path="field"/><form:hidden path="requestKey"/>
<section class="erp-resource-section"><h2><spring:message code="config.template"/></h2><div class="fcms-section-body">
<dl class="fcms-details client-account-context"><div><dt><spring:message code="client.category"/></dt><dd><spring:message code="${categoryLabels[clientAccountCategory]}"/></dd></div><div><dt><spring:message code="client.accounts.field"/></dt><dd><spring:message code="${selectedField.label()}"/></dd></div></dl>
<div class="fcms-field"><form:label path="transactionId"><spring:message code="config.transaction"/></form:label>
<c:url var="transactionChoicesUrl" value="/accounting/config/transactions/client-finance/choices"><c:param name="category" value="${clientAccountCategory}"/><c:param name="field" value="${mappingForm.field}"/></c:url>
<spring:bind path="mappingForm.transactionId"><form:select path="transactionId" required="required" aria-invalid="${status.error}" aria-describedby="transactionId.errors" data-choice-url="${transactionChoicesUrl}">
<form:option value=""><spring:message code="select.select"/></form:option><c:forEach items="${transactionChoices}" var="choice"><form:option value="${choice.id()}"><c:out value="${choice.name()}"/></form:option></c:forEach></form:select></spring:bind>
<form:errors path="transactionId" id="transactionId.errors" cssClass="fcms-error" element="div"/></div>
<div class="fcms-field"><form:label path="reason"><spring:message code="common.reason"/></form:label><spring:bind path="mappingForm.reason"><form:textarea path="reason" rows="3" maxlength="500" required="required" aria-invalid="${status.error}" aria-describedby="reason.errors"/></spring:bind><form:errors path="reason" id="reason.errors" cssClass="fcms-error" element="div"/></div>
</div></section>
<form:errors path="" cssClass="fcms-alert" element="div" role="alert"/>
<div class="fcms-form-actions"><a class="app-btn btn-neutral" href="<c:url value='/accounting/config/transactions/client-finance'><c:param name='category' value='${clientAccountCategory}'/></c:url>"><spring:message code="common.cancel"/></a><button class="app-btn btn-launch" type="submit"><spring:message code="client.accounts.propose"/></button></div>
</form:form></div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
