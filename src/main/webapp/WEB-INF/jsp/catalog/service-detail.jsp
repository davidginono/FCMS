<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="recordUrl" value="${baseUrl}/${definition.id()}"/>
<div class="resource-detail" data-service-detail>
<ui:detailHeader title="${definition.label(pageContext.response.locale)}">
<c:if test="${permissions.contains('catalog.manage') and permissions.contains('accounting.read')}">
<a class="app-btn btn-neutral" href="<c:url value='${recordUrl}/edit'/>"><spring:message code="common.edit"/></a></c:if>
<c:if test="${not empty ledger}"><a class="app-btn btn-neutral" href="<c:url value='/reports/services?serviceId=${definition.id()}'/>"><spring:message code="catalog.reports"/></a></c:if>
</ui:detailHeader>
<div data-detail-panels>
<section class="erp-resource-section" id="overview" data-detail-panel="<spring:message code='catalog.overview'/>"><h2><spring:message code="catalog.overview"/></h2>
<div class="fcms-section-body"><dl class="detail-facts">
<div><dt><spring:message code="catalog.nameEn"/></dt><dd><c:out value="${definition.nameEn()}"/></dd></div>
<div><dt><spring:message code="catalog.nameSw"/></dt><dd><c:out value="${definition.nameSw()}"/></dd></div>
<div><dt><spring:message code="common.status"/></dt><dd><ui:detailStatus state="${definition.active()?'ACTIVE':'INACTIVE'}"/></dd></div>
<div><dt><spring:message code="catalog.typeIds"/></dt><dd><c:forEach items="${eligible}" var="type" varStatus="n">${n.first?'':', '}<c:out value="${type.label(pageContext.response.locale)}"/></c:forEach></dd></div>
<c:if test="${not empty activity}"><div><dt><spring:message code="catalog.activityId"/></dt><dd><c:choose>
<c:when test="${permissions.contains('accounting.setup')}"><a class="resource-table-id-link" href="<c:url value='/accounting/config/activities/${activity.id()}'/>"><c:out value="${activity.name()}"/></a></c:when>
<c:otherwise><c:out value="${activity.name()}"/></c:otherwise></c:choose></dd></div></c:if>
</dl></div></section>
<c:if test="${permissions.contains('accounting.read')}">
<section id="fields" data-detail-panel="<spring:message code='catalog.serviceFields'/>" class="erp-table-wrap" data-resource-table="service-fields" data-table-wrap>
<div class="app-table-titlebar"><h2><spring:message code="catalog.serviceFields"/></h2></div>
<div class="aws-filter-toolbar"><label for="fieldSearch"><spring:message code="table.searchPage"/>
<input type="search" class="aws-control" id="fieldSearch" maxlength="100" data-aws-table-search data-field-search></label></div>
<div class="erp-table-scroll"><table class="erp-table" data-table-sort-mode="local"><thead><tr>
<th scope="col"><spring:message code="catalog.financialField"/></th><th scope="col"><spring:message code="catalog.accountCode"/></th>
<th scope="col"><spring:message code="catalog.account"/></th><th scope="col"><spring:message code="gl.classification"/></th><th scope="col"><spring:message code="catalog.feeReceivable"/></th><th scope="col"><spring:message code="catalog.mainFee"/></th></tr></thead>
<tbody><c:forEach items="${serviceFields}" var="f"><tr data-field-record>
<td><c:out value="${f.label(pageContext.response.locale)}"/></td>
<td><a class="resource-table-id-link" href="<c:url value='/accounting/accounts/${f.accountId()}'/>"><c:out value="${f.code()}"/></a></td>
<td><c:out value="${f.account()}"/></td><td><spring:message code="catalog.class.${f.classification()}"/></td><td><spring:message code="catalog.${f.feeReceivable()}"/></td><td><spring:message code="catalog.${f.mainFee()}"/></td></tr></c:forEach>
<c:if test="${empty serviceFields}"><tr><td colspan="6"><span class="resource-table-empty-message"><spring:message code="common.noRecords"/></span></td></tr></c:if>
</tbody></table></div></section></c:if>
<c:if test="${not empty ledger}">
<div id="subledgers" data-detail-panel="<spring:message code='catalog.subledgers'/>">
<c:set var="records" value="${ledger}"/><c:set var="baseUrl" value="${recordUrl}"/><c:set var="resourceKey" value="service-ledger"/>
<section class="erp-table-wrap" data-resource-table="${resourceKey}" data-table-wrap data-table-page-size="${query.size}">
<div class="app-table-titlebar"><h2><spring:message code="catalog.subledgers"/> (TZS)</h2><div class="app-table-toolbar"></div></div>
<c:set var="hideDateFilters" value="true"/>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
<div class="erp-table-scroll"><table class="erp-table"><thead><tr>
<c:forTokens items="client,account,billed,received,closing,costs" delims="," var="key">
<c:url var="sortUrl" value="${recordUrl}"><c:param name="search" value="${query.search}"/><c:param name="size" value="${query.size}"/>
<c:param name="sort" value="${key}"/><c:param name="direction" value="${query.sort eq key and query.direction eq 'asc'?'desc':'asc'}"/></c:url>
<th scope="col" aria-sort="${query.sort eq key?(query.direction eq 'asc'?'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value='${sortUrl}'/>#subledgers"><spring:message code="catalog.${key}"/></a></th></c:forTokens><th scope="col" data-table-actions-header><spring:message code="common.actions"/></th>
</tr></thead><tbody>
<c:forEach items="${ledger.rows()}" var="b"><tr>
<c:url var="history" value="/reports/services/movements"><c:param name="serviceId" value="${definition.id()}"/><c:param name="clientKey" value="${b.key()}"/></c:url>
<td><a class="resource-table-id-link" href="<c:out value='${history}'/>"><c:out value="${b.client()}"/></a></td>
<td><c:out value="${b.code()} ${b.account()}"/></td>
<c:forEach items="${[b.billed(),b.received(),b.closing(),b.costs()]}" var="amount"><td data-table-number><fmt:formatNumber value="${amount}" pattern="#,##0.00"/></td></c:forEach>
<td><a class="app-btn btn-neutral" href="<c:out value='${history}'/>"><spring:message code="catalog.movements"/></a></td>
</tr></c:forEach>
<c:if test="${empty ledger.rows()}"><tr><td colspan="7"><span class="resource-table-empty-message"><spring:message code="${empty query.search?'common.noRecords':'table.noMatches'}"/></span></td></tr></c:if>
</tbody></table></div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
</section>
<c:if test="${not empty controls}">
<section class="erp-table-wrap" data-resource-table="service-reconciliation" data-table-wrap>
<div class="app-table-titlebar"><h2><spring:message code="catalog.reconcile"/> (TZS)</h2></div>
<div class="aws-filter-toolbar"><label for="reconcileSearch"><spring:message code="table.searchPage"/>
<input type="search" class="aws-control" id="reconcileSearch" maxlength="100" data-aws-table-search></label></div>
<div class="erp-table-scroll"><table class="erp-table" data-table-sort-mode="local"><thead><tr>
<th scope="col"><spring:message code="catalog.account"/></th>
<th scope="col"><spring:message code="catalog.glBalance"/></th><th scope="col"><spring:message code="catalog.allBalances"/></th><th scope="col"><spring:message code="catalog.difference"/></th></tr></thead>
<tbody><c:forEach items="${controls}" var="r"><tr><td><c:out value="${r.code()} ${r.name()}"/></td>
<c:forEach items="${[r.general(),r.clients(),r.difference()]}" var="amount"><td data-table-number><fmt:formatNumber value="${amount}" pattern="#,##0.00"/></td></c:forEach>
</tr></c:forEach></tbody></table></div></section></c:if>
</div></c:if></div></div>
<script defer src="<c:url value='/js/service-detail.js?v=64'/>"></script>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
