<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>

<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>

<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261124-activities'/>">


<div class="app-page-header"><h1 class="app-page-title"><spring:message code="voucher.title.${voucherKind}"/></h1></div>

<spring:message code="voucher.manual" var="voucherManual"/><spring:message code="voucher.defaultActivity" var="voucherDefaultActivity"/><spring:message code="voucher.chooseTransaction" var="voucherChooseTransaction"/><spring:message code="voucher.error.lookup" var="voucherLookupError"/><spring:message code="voucher.error.rowLimit" var="voucherRowLimit"/>

<c:url var="postUrl" value="${baseUrl}"/>

<form:form modelAttribute="voucherForm" method="post" action="${postUrl}" cssClass="fcms-form voucher-form" data-resource-create="true" data-resource-form-page="true" data-financial-form="true" data-voucher-form="true" data-voucher-base="${postUrl}" data-kind="${voucherKind}" data-manual-activity="${voucherManual}" data-default-activity="${voucherDefaultActivity}" data-choose-transaction="${voucherChooseTransaction}" data-lookup-error="${voucherLookupError}" data-row-limit="${voucherRowLimit}">

<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><form:hidden path="requestKey"/>
<c:if test="${voucherForm.pettyCashExpense}"><form:hidden path="pettyCashExpense"/><form:hidden path="moneyAccountId"/><span hidden data-petty-account="${pettyCashAccount.id()}"><c:out value="${pettyCashAccount.code()} ${pettyCashAccount.name()}"/></span></c:if>

<section class="erp-resource-section"><h2><spring:message code="voucher.information"/></h2><div class="fcms-section-body"><div class="voucher-grid">

<div class="fcms-field">
    <label for="clientCategory"><spring:message code="service.clientCategory"/></label>
    <form:select path="clientCategory" id="clientCategory" data-voucher-client-category="true">
        <form:option value=""><spring:message code="common.all"/></form:option>
        <c:forEach items="${catalogTypes}" var="clientType"><form:option value="${clientType.slug()}" label="${clientType.label(pageContext.response.locale)}"/></c:forEach>
    </form:select>
    <form:errors path="clientCategory" cssClass="fcms-error"/>
</div>
<div class="fcms-field"><label for="clientKey"><spring:message code="common.client"/></label><form:select path="clientKey" id="clientKey" data-choice-url="${pageContext.request.contextPath}${baseUrl}/clients?category=${voucherForm.clientCategory}" data-voucher-client="true"><form:option value=""/><c:if test="${not empty selectedClient}"><form:option value="${selectedClient.id()}"><c:out value="${selectedClient.getLabel()}"/></form:option></c:if><c:forEach items="${clientChoices}" var="clientChoice"><c:if test="${clientChoice.id() ne selectedClient.id()}"><form:option value="${clientChoice.id()}" label="${clientChoice.getLabel()}"/></c:if></c:forEach></form:select><form:errors path="clientKey" cssClass="fcms-error"/></div>

<div class="fcms-field"><label for="activityChoice"><spring:message code="voucher.defaultActivity"/></label><form:select path="activityChoice" id="activityChoice" data-voucher-activity="true" data-choice-url="${voucherForm.pettyCashExpense?'':pageContext.request.contextPath.concat(baseUrl).concat('/activities')}"><form:option value=""><spring:message code="voucher.manual"/></form:option><c:if test="${equityAllowed}"><form:option value="EQUITY"><spring:message code="equity.activity"/></form:option></c:if><c:if test="${not voucherForm.pettyCashExpense}"><form:options items="${activities}" itemValue="id" itemLabel="name"/></c:if></form:select><form:errors path="activityChoice" cssClass="fcms-error"/><form:errors path="activityId" cssClass="fcms-error"/></div>

<c:if test="${not voucherForm.equity and not voucherForm.pettyCashExpense}">
<div class="fcms-field"><label for="additionalActivity"><spring:message code="voucher.addActivity"/></label>
<select id="additionalActivity" name="additionalActivity" data-choice-url="${pageContext.request.contextPath}${baseUrl}/activities?configuredOnly=true">
<option value=""></option><c:forEach items="${activities}" var="activity"><option value="${activity.id()}"><c:out value="${activity.name()}"/></option></c:forEach>
</select><button type="submit" name="activityAction" value="add" formnovalidate data-native-form-command class="app-btn btn-neutral"><spring:message code="common.add"/></button>
</div>
<c:forEach items="${selectedActivities}" var="selectedActivity">
<div class="voucher-row-toolbar"><span><c:out value="${selectedActivity.name()}"/></span>
<button type="submit" class="app-btn btn-neutral" name="activityAction" value="row-${selectedActivity.id()}" formnovalidate data-native-form-command><spring:message code="voucher.addTransaction"/></button>
<button type="submit" class="app-btn btn-neutral" name="activityAction" value="remove-${selectedActivity.id()}" formnovalidate data-native-form-command><spring:message code="common.remove"/></button>
</div>
<c:if test="${confirmRemoveActivity eq selectedActivity.id()}"><div class="fcms-alert" role="alert">
<spring:message code="voucher.removeActivityConfirm"/>
<button type="submit" class="app-btn btn-neutral" name="activityAction" value="confirm-${selectedActivity.id()}" formnovalidate data-native-form-command><spring:message code="common.remove"/></button>
</div></c:if>
</c:forEach>
</c:if>
<button type="submit" name="action" value="refresh" formnovalidate data-native-form-command class="app-btn btn-neutral"><spring:message code="equity.updateFields"/></button>
<spring:bind path="voucherForm.equityChoice"><c:set var="equityChoiceInvalid" value="${status.error}"/></spring:bind><div class="fcms-field" data-equity-only ${voucherForm.equity?'':'hidden'}><label for="equityChoice"><spring:message code="equity.movementType"/></label><form:select path="equityChoice" id="equityChoice" aria-invalid="${equityChoiceInvalid}" aria-describedby="${equityChoiceInvalid?'equityChoice-error':''}" data-equity-control="true" disabled="${not voucherForm.equity}" required="${voucherForm.equity?'required':null}"><form:option value=""><spring:message code="equity.choose"/></form:option><c:if test="${equityChoiceUnavailable}"><form:option value="${voucherForm.equityChoice}"><spring:message code="equity.unavailable"/></form:option></c:if><c:forEach items="${equityOptions}" var="option"><form:option value="${option.value()}"><c:choose><c:when test="${not empty option.classification().name()}"><c:out value="${pageContext.response.locale.language=='sw' and not empty option.classification().nameSw()?option.classification().nameSw():option.classification().name()}"/></c:when><c:otherwise><spring:message code="gl.equity.movement.${option.classification().category()}"/></c:otherwise></c:choose></form:option></c:forEach></form:select><form:errors path="equityChoice" id="equityChoice-error" cssClass="fcms-error"/></div>
<spring:bind path="voucherForm.equityReason"><c:set var="equityReasonInvalid" value="${status.error}"/></spring:bind><div class="fcms-field" data-equity-only ${voucherForm.equity?'':'hidden'}><label for="equityReason"><spring:message code="common.reason"/></label><form:textarea path="equityReason" id="equityReason" aria-invalid="${equityReasonInvalid}" aria-describedby="${equityReasonInvalid?'equityReason-error':''}" rows="2" maxlength="500" data-equity-control="true" disabled="${not voucherForm.equity}" required="${voucherForm.equity?'required':null}"/><form:errors path="equityReason" id="equityReason-error" cssClass="fcms-error"/></div>
<ui:field path="date" label="common.date" type="date"/>

<div class="fcms-field"><label for="voucher-number"><spring:message code="gl.voucherId"/></label><output id="voucher-number" data-voucher-number role="status" aria-live="polite"></output><button type="button" class="app-btn btn-neutral" data-number-retry hidden><spring:message code="voucher.retry"/></button><span data-number-error class="voucher-number-error" role="alert" hidden><spring:message code="voucher.error.number"/></span></div>

<c:if test="${voucherKind!='JOURNAL'}"><ui:field path="party" label="${voucherKind=='RECEIPT'?'voucher.receivedFrom':'voucher.paidTo'}"/>

</c:if>

<ui:field path="reference" label="common.reference"/>

<div class="fcms-field" data-service-year data-annual="${annualActivities}" ${not hasConfiguredRows ? 'hidden' : ''}>
    <label for="financialYearId"><spring:message code="report.year"/></label>
    <form:select path="financialYearId" id="financialYearId" disabled="${not hasConfiguredRows}">
        <form:option value=""/>
        <c:forEach items="${serviceYears}" var="serviceYear"><form:option value="${serviceYear.id()}" label="${serviceYear.label()}"/></c:forEach>
    </form:select>
    <form:errors path="financialYearId" cssClass="fcms-error"/>
</div>


</div><details class="voucher-additional" ${not empty voucherForm.description or not empty voucherForm.evidenceReference?'open':''}><summary><spring:message code="voucher.additional"/></summary><ui:field path="description" label="common.description"/><ui:field path="evidenceReference" label="gl.evidence"/></details></div></section>

<section class="erp-resource-section"><h2 class="voucher-section-toolbar"><span><spring:message code="voucher.transactions"/></span><noscript><button type="submit" class="app-btn btn-neutral" name="action" value="addRow" formnovalidate data-native-form-command><spring:message code="voucher.addTransaction"/></button></noscript><button type="button" class="app-btn btn-neutral" data-add-voucher-row><spring:message code="voucher.addTransaction"/></button></h2><div class="fcms-section-body"><div data-voucher-rows><c:forEach items="${voucherForm.rows}" var="row" varStatus="n"><%@ include file="row.jspf" %></c:forEach></div><form:errors path="rows" cssClass="fcms-error"/><div class="voucher-total"><spring:message code="voucher.total"/> (TZS): <output data-voucher-total>0.00</output></div><div data-voucher-status role="status"></div></div></section>

<c:if test="${not empty preview}"><section class="erp-resource-section" data-voucher-preview tabindex="-1"><h2><spring:message code="voucher.preview"/></h2><div class="fcms-section-body"><div class="erp-table-scroll"><table class="erp-table"><thead><tr><th>#</th><th><spring:message code="config.activity"/></th><th><spring:message code="gl.mapping.debitAccount"/></th><th><spring:message code="gl.mapping.creditAccount"/></th><th><spring:message code="common.amount"/></th></tr></thead><tbody><c:forEach items="${preview.rows()}" var="r"><c:forEach items="${r.postings()}" var="entry"><tr><td>${r.ordinal()}</td><td><c:out value="${r.activityName()}"/></td><td><c:if test="${entry.side()=='DEBIT'}"><c:out value="${entry.account().name()}"/></c:if></td><td><c:if test="${entry.side()=='CREDIT'}"><c:out value="${entry.account().name()}"/></c:if></td><td><fmt:formatNumber value="${entry.amount()}" minFractionDigits="2" maxFractionDigits="2"/></td></tr></c:forEach></c:forEach></tbody></table></div>
<c:forEach items="${preview.serviceRows()}" var="serviceRow">
    <c:if test="${not empty serviceRow.balance()}">
        <dl class="resource-table-totals">
            <div><dt><spring:message code="service.expected"/> (#${serviceRow.ordinal()})</dt><dd><fmt:formatNumber value="${serviceRow.balance().expected()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div>
            <div><dt><spring:message code="service.received"/></dt><dd><fmt:formatNumber value="${serviceRow.balance().received()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div>
            <div><dt><spring:message code="service.outstanding"/></dt><dd><fmt:formatNumber value="${serviceRow.balance().outstanding()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div>
        </dl>
    </c:if>
</c:forEach><div class="voucher-total"><spring:message code="voucher.total"/> (TZS): <fmt:formatNumber value="${preview.total()}" minFractionDigits="2" maxFractionDigits="2"/></div></div></section></c:if>

<form:errors path="" cssClass="fcms-alert" element="div" role="alert"/><form:errors path="requestKey" cssClass="fcms-alert" element="div" role="alert"/>

<div class="fcms-form-actions"><a class="app-btn btn-neutral" href="<c:url value='${baseUrl}'/>"><spring:message code="common.cancel"/></a><button class="app-btn btn-neutral" type="submit" name="action" value="draft"><spring:message code="voucher.saveDraft"/></button><button class="app-btn btn-neutral" type="submit" name="action" value="preview"><spring:message code="voucher.preview"/></button><button class="app-btn btn-launch" type="submit" name="action" value="submit"><spring:message code="voucher.submit"/></button></div>

<template data-voucher-entry-template><div class="voucher-split-entry" data-split-entry><input type="hidden" data-entry-field="side"><div class="fcms-field"><label data-entry-account-label></label><select data-entry-field="accountId" required><option value=""></option></select></div><div class="fcms-field"><label data-entry-amount-label><spring:message code="common.amount"/></label><input data-entry-field="amount" type="number" min="0.01" max="999999999999.99" step="0.01" inputmode="decimal" required></div><button type="button" class="app-btn btn-neutral" data-remove-entry><spring:message code="common.remove"/></button></div></template>
<span hidden data-debit-label><spring:message code="gl.mapping.debitAccount"/></span><span hidden data-credit-label><spring:message code="gl.mapping.creditAccount"/></span>
</form:form><script defer src="<c:url value='/js/accounting-entry.js?v=service-ledger63'/>"></script>

<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
