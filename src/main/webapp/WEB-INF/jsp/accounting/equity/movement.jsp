<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="equity.setMovement"/> #<c:out value="${journal.id()}"/></h1></div>
<c:url var="saveUrl" value="/accounting/statements/movements/${journal.id()}"/>
<form:form modelAttribute="movementForm" action="${saveUrl}" method="post" cssClass="fcms-form" data-resource-create="true" data-resource-form-page="true">
<input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><form:hidden path="requestKey"/><form:hidden path="revision"/>
<section class="erp-resource-section"><h2><spring:message code="common.details"/></h2><div class="fcms-section-body">
<div class="fcms-field"><label for="choice"><spring:message code="equity.movementType"/></label><form:select path="choice" id="choice" required="true"><form:option value=""><spring:message code="equity.choose"/></form:option><c:if test="${choiceUnavailable}"><form:option value="${movementForm.choice}"><spring:message code="equity.unavailable"/></form:option></c:if><c:forEach items="${options}" var="option"><form:option value="${option.value()}"><c:choose><c:when test="${not empty option.classification().name()}"><c:out value="${pageContext.response.locale.language=='sw' and not empty option.classification().nameSw()?option.classification().nameSw():option.classification().name()}"/></c:when><c:otherwise><spring:message code="gl.equity.movement.${option.classification().category()}"/></c:otherwise></c:choose></form:option></c:forEach></form:select><form:errors path="choice" cssClass="fcms-error"/></div>
<div class="fcms-field"><label for="reason"><spring:message code="common.reason"/></label><form:textarea path="reason" id="reason" maxlength="500" required="true"/><form:errors path="reason" cssClass="fcms-error"/></div>
</div></section>
<form:errors path="" cssClass="fcms-alert" element="div" role="alert"/><form:errors path="revision" cssClass="fcms-error"/><form:errors path="requestKey" cssClass="fcms-error"/>
<div class="fcms-form-actions"><a class="app-btn btn-neutral" href="<c:url value='/accounting/statements/movements'/>"><spring:message code="common.cancel"/></a><button class="app-btn btn-launch" type="submit"><spring:message code="gl.reporting.submit"/></button></div>
</form:form>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
