<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="equity.${itemType}"/></h1></div>
<c:url var="saveUrl" value="/accounting/statements/layout/${itemType}/${itemIndex}"/>
<form:form modelAttribute="layoutForm" action="${saveUrl}" method="post" cssClass="fcms-form" data-resource-create="true" data-resource-form-page="true">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><form:hidden path="requestKey"/><form:hidden path="revision"/>
<section class="erp-resource-section"><h2><spring:message code="common.details"/></h2><div class="fcms-section-body">
<ui:field path="name" label="common.name"/><ui:field path="nameSw" label="equity.nameSw"/><ui:field path="position" label="equity.position" type="number"/>
<c:choose><c:when test="${itemType=='groups'}">
<div class="fcms-field"><label for="accounts"><spring:message code="gl.accounts"/></label><form:select path="accounts" id="accounts" multiple="true"><form:options items="${accounts}" itemValue="id" itemLabel="name"/></form:select><form:errors path="accounts" cssClass="fcms-error"/></div>
<div class="fcms-field"><label><form:checkbox path="retained"/> <spring:message code="equity.retained"/></label><form:errors path="retained" cssClass="fcms-error"/></div>
</c:when><c:otherwise><div class="fcms-field"><label for="category"><spring:message code="equity.movementType"/></label><form:select path="category" id="category"><form:option value=""><spring:message code="equity.choose"/></form:option><c:forEach items="${types}" var="type"><form:option value="${type}"><spring:message code="gl.equity.movement.${type}"/></form:option></c:forEach></form:select><form:errors path="category" cssClass="fcms-error"/></div></c:otherwise></c:choose>
<div class="fcms-field"><label for="reason"><spring:message code="common.reason"/></label><form:textarea path="reason" id="reason" maxlength="500" required="true"/><form:errors path="reason" cssClass="fcms-error"/></div>
<div class="fcms-field"><label><form:checkbox path="remove"/> <spring:message code="equity.remove"/></label></div>
</div></section>
<form:errors path="" cssClass="fcms-alert" element="div" role="alert"/><form:errors path="revision" cssClass="fcms-error"/><form:errors path="requestKey" cssClass="fcms-error"/>
<div class="fcms-form-actions"><a class="app-btn btn-neutral" href="<c:url value='/accounting/statements/layout'/>"><spring:message code="common.cancel"/></a><button class="app-btn btn-launch" type="submit"><spring:message code="gl.reporting.submit"/></button></div>
</form:form>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
