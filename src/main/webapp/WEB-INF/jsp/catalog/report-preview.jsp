<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<link rel="stylesheet" href="<c:url value='/css/financial-statements.css'/>">
<c:url var="parameters" value="/reports/services"><c:param name="serviceId" value="${filter.serviceId()}"/><c:param name="asOf" value="${filter.asOf()}"/>
<c:param name="type" value="${filter.type()}"/><c:param name="region" value="${filter.region()}"/>
<c:param name="status" value="${filter.status()}"/><c:param name="clientKey" value="${filter.clientKey()}"/></c:url>
<div class="app-page-header fs-report-header" data-report-print>
<h1 class="app-page-title"><spring:message code="gl.preview"/></h1>
<div class="app-actions">
<a class="app-btn btn-neutral" href="<c:out value='${parameters}'/>#parameters"><spring:message code="catalog.changeParameters"/></a>
<div class="fcms-alert" data-message-type="error" data-client-print-error role="alert" hidden><spring:message code="client.profile.printFailed"/></div>
<c:if test="${permissions.contains('client.export')}">
<c:forTokens items="print,pdf,excel" delims="," var="format">
<c:url var="url" value="/reports/services/${format eq 'print'?'print':(format eq 'pdf'?'print.pdf':'export.xlsx')}"><c:param name="serviceId" value="${filter.serviceId()}"/><c:param name="asOf" value="${filter.asOf()}"/>
<c:param name="type" value="${filter.type()}"/><c:param name="region" value="${filter.region()}"/>
<c:param name="status" value="${filter.status()}"/><c:param name="clientKey" value="${filter.clientKey()}"/></c:url>
<a class="app-btn btn-neutral" <c:if test="${format eq 'print'}">data-client-print</c:if> href="<c:out value='${url}'/>"><ui:reportExport format="${format}"/></a>
</c:forTokens></c:if></div></div>
<div class="fs-workspace service-statement"><%@ include file="/WEB-INF/jsp/accounting/statement-paper.jspf" %></div>
<nav class="fs-pager" aria-label="<spring:message code='catalog.reports'/>"><c:forEach items="${[-1,1]}" var="step">
<c:if test="${step lt 0 ? filter.page() gt 0 : hasNext}">
<c:url var="pageUrl" value="/reports/services/preview"><c:param name="serviceId" value="${filter.serviceId()}"/><c:param name="asOf" value="${filter.asOf()}"/>
<c:param name="type" value="${filter.type()}"/><c:param name="region" value="${filter.region()}"/>
<c:param name="status" value="${filter.status()}"/><c:param name="clientKey" value="${filter.clientKey()}"/><c:param name="page" value="${filter.page()+step}"/></c:url>
<a class="app-btn btn-neutral" href="<c:out value='${pageUrl}'/>"><spring:message code="${step lt 0?'common.previous':'common.next'}"/></a>
</c:if></c:forEach></nav>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
