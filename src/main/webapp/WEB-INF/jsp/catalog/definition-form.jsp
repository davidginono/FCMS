<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="${catalogKind eq 'SERVICE' ? (empty id ? 'catalog.createService' : 'catalog.editService') : catalogTitle}"/></h1></div>
<c:set var="cancelUrl" value="${baseUrl}"/><c:url var="actionUrl" value="${formAction}"/><form:form action="${actionUrl}" modelAttribute="form" cssClass="fcms-form client-profile-form" data-resource-form-page="true" data-resource-create="true"><form:hidden path="revision"/><form:hidden path="requestKey"/><form:errors path="requestKey" cssClass="fcms-error"/><section class="erp-resource-section"><h2><spring:message code="${catalogTitle}"/></h2><div class="fcms-section-body client-profile-fields">
<div class="fcms-field"><label for="nameEn"><spring:message code="catalog.nameEn"/></label><form:input path="nameEn" maxlength="100" required="required"/><form:errors path="nameEn" cssClass="fcms-error"/></div><div class="fcms-field"><label for="nameSw"><spring:message code="catalog.nameSw"/></label><form:input path="nameSw" maxlength="100" required="required"/><form:errors path="nameSw" cssClass="fcms-error"/></div><c:choose><c:when test="${catalogKind eq 'TYPE'}"><div class="fcms-field"><label for="prefix"><spring:message code="catalog.prefix"/></label><form:input path="prefix" maxlength="12" pattern="[A-Z][A-Z0-9]{0,11}" readonly="${not empty id}" required="required"/><form:errors path="prefix" cssClass="fcms-error"/></div></c:when><c:otherwise>
<div class="fcms-field">
    <label for="typeIds"><spring:message code="catalog.typeIds"/></label>
    <spring:message code="status.INACTIVE" var="inactiveTypeLabel"/>
    <form:select path="typeIds" multiple="multiple" required="required" data-multiselect="true" data-searchable="true">
        <c:forEach items="${types}" var="type">
            <c:set var="typeName" value="${type.label(pageContext.response.locale)}"/>
            <form:option value="${type.id()}" htmlEscape="true"
                         label="${type.active() ? typeName : typeName.concat(' · ').concat(inactiveTypeLabel)}"
                         disabled="${not type.active() and not form.typeIds.contains(type.id())}"/>
        </c:forEach>
    </form:select>
    <form:errors path="typeIds" cssClass="fcms-error"/>
</div>
</c:otherwise></c:choose><c:if test="${not empty id}"><div class="fcms-field"><label class="fcms-check-label" for="active"><form:checkbox path="active"/> <spring:message code="catalog.active"/></label><form:errors path="active" cssClass="fcms-error"/></div></c:if></div></section><c:if test="${catalogKind eq 'SERVICE'}">
<section class="erp-resource-section" data-service-editor><h2><spring:message code="catalog.serviceFields"/></h2>
<div class="fcms-section-body">
<form:errors path="fields" cssClass="fcms-error"/>
<c:if test="${empty accountChoices}"><div class="fcms-alert" role="status" data-message-type="warning"><spring:message code="catalog.noAccounts"/>
<c:if test="${permissions.contains('accounting.setup')}"><a href="<c:url value='/accounting/accounts'/>" target="_blank" rel="noopener"><spring:message code="catalog.coa"/></a></c:if></div></c:if>
<c:forEach items="${form.fields}" var="field" varStatus="row">
<c:set var="prefix" value="fields[${row.index}]"/>
<fieldset class="fcms-form-group" data-service-field><legend><spring:message code="catalog.financialField"/> <span data-field-number>${row.count}</span></legend>
<div class="client-profile-fields">
<c:forTokens items="nameEn,nameSw" delims="," var="name">
<div class="fcms-field"><label for="${name}-${row.index}"><spring:message code="catalog.${name}"/></label>
<form:input path="${prefix}.${name}" id="${name}-${row.index}" required="required" maxlength="100"/>
<form:errors path="${prefix}.${name}" cssClass="fcms-error"/></div>
</c:forTokens>
<div class="fcms-field"><label for="account-${row.index}"><spring:message code="catalog.account"/></label>
<form:select path="${prefix}.accountId" id="account-${row.index}" required="required" data-choice-url="${pageContext.request.contextPath}/accounting/accounts/choices?parentMode=SERVICE">
<form:option value=""><spring:message code="common.select"/></form:option><c:forEach items="${accountChoices}" var="a">
<form:option value="${a.id()}" label="${a.name()}" data-classification="${a.classification()}"/></c:forEach>
</form:select><form:errors path="${prefix}.accountId" cssClass="fcms-error"/></div>
<div class="fcms-field"><label for="classification-${row.index}"><spring:message code="gl.classification"/></label>
<output id="classification-${row.index}" data-field-class data-asset="<spring:message code='catalog.class.ASSET'/>" data-income="<spring:message code='catalog.class.INCOME'/>" data-expense="<spring:message code='catalog.class.EXPENSE'/>"><c:forEach items="${accountChoices}" var="a"><c:if test="${a.id() eq field.accountId}"><spring:message code="catalog.class.${a.classification()}"/></c:if></c:forEach></output></div>
<c:forTokens items="feeReceivable,mainFee" delims="," var="flag">
<div class="fcms-field"><label class="fcms-check-label" for="${flag}-${row.index}"><input type="checkbox" id="${flag}-${row.index}" name="${prefix}.${flag}" value="true" data-fee-flag="${flag}" ${field[flag]?'checked':''}> <spring:message code="catalog.${flag}"/></label>
<form:errors path="${prefix}.${flag}" cssClass="fcms-error"/></div>
</c:forTokens></div>
<div class="fcms-form-actions" data-field-actions>
<button ${not row.first ? '' : 'hidden'} type="submit" name="command" value="up-${row.index}" class="app-btn btn-neutral" formnovalidate data-native-form-command><spring:message code="catalog.moveUp"/></button>
<button ${not row.last ? '' : 'hidden'} type="submit" name="command" value="down-${row.index}" class="app-btn btn-neutral" formnovalidate data-native-form-command><spring:message code="catalog.moveDown"/></button>
<button ${fn:length(form.fields) gt 1 ? '' : 'hidden'} type="submit" name="command" value="remove-${row.index}" class="app-btn btn-neutral" formnovalidate data-native-form-command><spring:message code="common.remove"/></button>
</div></fieldset></c:forEach>
<button ${fn:length(form.fields) lt 32 ? '' : 'hidden'} type="submit" class="app-btn btn-neutral" name="command" value="add" formnovalidate data-native-form-command><spring:message code="catalog.fieldNew"/></button>
</div></section></c:if>
<%@ include file="actions.jspf" %></form:form>
<c:if test="${catalogKind eq 'SERVICE'}"><script defer src="<c:url value='/js/service-fields.js?v=64'/>"></script></c:if>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>

