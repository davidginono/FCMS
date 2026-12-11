<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="recordUrl" value="${baseUrl}/${definition.id()}"/>
<c:set var="fieldCreationUrl" value="${recordUrl}/fields/new"/>
<div class="resource-detail"><ui:detailHeader title="${definition.label(pageContext.response.locale)}">
<c:if test="${permissions.contains('catalog.manage')}"><a class="app-btn btn-neutral" href="<c:url value='${recordUrl}/edit'/>"><spring:message code="common.edit"/></a><a class="app-btn btn-neutral" href="<c:url value='${fieldCreationUrl}'/>"><spring:message code="catalog.fieldNew"/></a></c:if>
<c:if test="${catalogKind eq 'TYPE' and permissions.contains('client.read')}"><a class="app-btn btn-neutral" href="<c:url value='/clients/${definition.slug()}'/>"><spring:message code="catalog.register"/></a></c:if>
</ui:detailHeader>
<section class="erp-resource-section"><h2><spring:message code="catalog.CLIENT"/></h2><div class="fcms-section-body">
<c:forEach items="${fields}" var="f"><div class="detail-facts"><c:out value="${f.label(pageContext.response.locale)}"/> · <spring:message code="catalog.${f.type()}"/>
<c:if test="${permissions.contains('catalog.manage')}"><form method="post" action="<c:url value='${recordUrl}/fields/${f.id()}/retire'/>"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="revision" value="${definition.revision()}"><button class="app-btn btn-neutral"><spring:message code="catalog.retire"/></button></form></c:if></div></c:forEach>
<c:if test="${empty fields}"><spring:message code="common.noRecords"/></c:if></div></section></div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>

