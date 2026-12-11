<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<link rel="stylesheet" href="<c:url value='/css/financial-statements.css'/>">
<div class="fs-workspace"><section class="fs-paper-scroll" tabindex="0" aria-label="<spring:message code='catalog.movements'/>">
<article class="fs-paper fs-statement"><h2><spring:message code="catalog.movements"/></h2>
<div class="fs-paper-meta"><strong><c:if test="${not empty movements}"><c:out value="${movements[0].client()}"/></c:if></strong>
<span><spring:message code="catalog.asOf"/> <c:out value="${appTime:date(filter.asOf())}"/> · TZS</span></div>
<table class="fs-table" data-table-sort-mode="none" data-table-sort-reason="financial-statement">
<thead><tr><th scope="col"><spring:message code="common.date"/></th><th scope="col"><spring:message code="catalog.reference"/></th><th scope="col"><spring:message code="catalog.account"/></th><th scope="col"><spring:message code="catalog.operation"/></th><th scope="col" class="fs-number"><spring:message code="common.amount"/></th></tr></thead>
<tbody><c:forEach items="${movements}" var="m">
<c:choose><c:when test="${empty m.route()}"><c:url var="voucher" value="/accounting/journals/${m.journal()}"/></c:when>
<c:otherwise><c:url var="voucher" value="/accounting/vouchers/${m.route() eq 'RECEIPT'?'receipts':m.route() eq 'PAYMENT'?'payments':'journals'}/${m.journal()}"/></c:otherwise></c:choose>
<tr><td><c:out value="${appTime:date(m.date())}"/></td><td><a class="fs-equity-drill" href="<c:out value='${voucher}'/>"><c:out value="${m.reference()}"/></a></td><td><c:out value="${m.account()}"/></td><td><spring:message code="catalog.${m.operation()}"/></td><td class="fs-number"><fmt:formatNumber value="${m.amount()}" pattern="#,##0.00"/></td></tr>
</c:forEach><c:if test="${empty movements}"><tr><td colspan="5"><spring:message code="common.noRecords"/></td></tr></c:if></tbody></table></article></section></div>
<nav class="fs-pager" aria-label="<spring:message code='catalog.movements'/>"><c:forEach items="${[-1,1]}" var="step"><c:if test="${step lt 0 ? filter.page() gt 0 : hasNext}">
<c:url var="pageUrl" value="/reports/services/movements"><c:param name="serviceId" value="${filter.serviceId()}"/><c:param name="asOf" value="${filter.asOf()}"/>
<c:param name="type" value="${filter.type()}"/><c:param name="region" value="${filter.region()}"/>
<c:param name="status" value="${filter.status()}"/><c:param name="clientKey" value="${filter.clientKey()}"/><c:param name="fieldId" value="${fieldId}"/><c:param name="page" value="${filter.page()+step}"/></c:url>
<a class="app-btn btn-neutral" href="<c:out value='${pageUrl}'/>"><spring:message code="${step lt 0?'common.previous':'common.next'}"/></a></c:if></c:forEach></nav>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
