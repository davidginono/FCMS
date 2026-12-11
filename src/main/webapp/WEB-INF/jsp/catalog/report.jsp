<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="baseUrl" value="/reports/services"/>
<c:set var="resourceKey" value="service-reports"/>
<section class="${empty options ? 'register-full-page ' : ''}erp-table-wrap resource-statuses" data-table-selection="single" data-resource-table="${resourceKey}" data-table-wrap data-table-page-size="${query.size}">
<div class="app-table-titlebar"><h1><spring:message code="catalog.reports"/></h1><div class="app-table-toolbar"></div></div>
<c:set var="hideDateFilters" value="true"/>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
<div class="erp-table-scroll"><table class="erp-table"><thead><tr>
<c:forTokens items="name,types,mainFees,status" delims="," var="key">
<c:url var="sortUrl" value="/reports/services"><c:param name="sort" value="${key}"/><c:param name="direction" value="${query.sort eq key and query.direction eq 'asc'?'desc':'asc'}"/><c:param name="search" value="${query.search}"/><c:param name="size" value="${query.size}"/></c:url>
<th scope="col" aria-sort="${query.sort eq key?(query.direction eq 'asc'?'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value='${sortUrl}'/>"><spring:message code="${key eq 'name'?'catalog.SERVICE':key eq 'types'?'catalog.typeIds':key eq 'mainFees'?'catalog.mainFees':'common.status'}"/></a></th>
</c:forTokens><th scope="col" data-table-actions-header><spring:message code="common.actions"/></th></tr></thead><tbody>
<c:forEach items="${records.rows()}" var="r">
<c:url var="choose" value="/reports/services"><c:param name="serviceId" value="${r.id()}"/><c:param name="search" value="${query.search}"/><c:param name="page" value="${query.page}"/><c:param name="sort" value="${query.sort}"/><c:param name="direction" value="${query.direction}"/><c:param name="size" value="${query.size}"/></c:url>
<tr><td><a class="resource-table-id-link" href="<c:out value='${choose}'/>#parameters" aria-current="${not empty filter and filter.serviceId() eq r.id()?'true':'false'}"><c:out value="${r.name()}"/></a></td>
<td><c:out value="${r.types()}" default="—"/></td><td><c:out value="${r.mainFees()}" default="—"/></td>
<td><ui:detailStatus state="${r.ready()?'READY':'SETUP_REQUIRED'}"/></td>
<td><a class="app-btn btn-neutral" href="<c:out value='${choose}'/>#parameters"><spring:message code="catalog.parameters"/></a>
<c:if test="${permissions.contains('catalog.manage') and permissions.contains('accounting.read')}">
<a class="app-btn btn-neutral" href="<c:url value='/catalog/services/${r.id()}/edit'/>"><spring:message code="catalog.editService"/></a>
</c:if></td></tr></c:forEach>
<c:if test="${empty records.rows()}"><tr><td colspan="5"><span class="resource-table-empty-message"><spring:message code="${empty query.search?'common.noRecords':'table.noMatches'}"/></span></td></tr></c:if>
</tbody></table></div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
</section>
<c:if test="${not empty options}">
<c:set var="selectedService" value="${options.service()}"/>
<form id="parameters" tabindex="-1" method="get" action="<c:url value='/reports/services/preview'/>" class="fcms-form service-parameters">
<input type="hidden" name="serviceId" value="${selectedService.id()}">
<section class="erp-resource-section"><h2><c:out value="${selectedService.name()}"/> · <spring:message code="catalog.parameters"/></h2>
<c:choose><c:when test="${not selectedService.ready()}">
<div class="fcms-section-body"><div class="fcms-alert" role="status" data-message-type="warning"><strong><spring:message code="catalog.setupRequired"/></strong> <spring:message code="catalog.${selectedService.issue()}"/></div>
<c:if test="${permissions.contains('catalog.manage') and permissions.contains('accounting.read')}">
<a class="app-btn btn-neutral" href="<c:url value='/catalog/services/${selectedService.id()}/edit'/>"><spring:message code="catalog.editService"/></a></c:if></div>
</c:when><c:otherwise>
<div class="fcms-section-body client-profile-fields">
<div class="fcms-field"><label for="asOf"><spring:message code="catalog.asOf"/></label><input id="asOf" type="date" name="asOf" value="${filter.asOf()}" required></div>
<div class="fcms-field"><label for="type"><spring:message code="catalog.TYPE"/></label>
<select id="type" name="type"><option value=""><spring:message code="common.all"/></option>
<c:forEach items="${options.types()}" var="t"><option value="<c:out value='${t.id()}'/>" ${filter.type() eq t.id()?'selected':''}><c:out value="${t.name()}"/></option></c:forEach></select></div>
<c:forTokens items="region,client" delims="," var="kind">
<c:set var="isClient" value="${kind eq 'client'}"/>
<div class="fcms-field"><label for="report-${kind}"><spring:message code="${isClient?'common.client':'client.region'}"/></label>
<select id="report-${kind}" name="${isClient?'clientKey':'region'}" data-choice-url="<c:url value='/reports/services/options/${kind}?serviceId=${selectedService.id()}'/>">
<option value=""><spring:message code="common.all"/></option>
<c:forEach items="${isClient?options.clients():options.regions()}" var="choice">
<option value="<c:out value='${choice.id()}'/>" ${(isClient?filter.clientKey():filter.region()) eq choice.id()?'selected':''}><c:out value="${choice.name()}"/></option>
</c:forEach></select></div></c:forTokens>
<div class="fcms-field"><label for="payment-status"><spring:message code="catalog.paymentStatus"/></label>
<select id="payment-status" name="status"><option value=""><spring:message code="common.all"/></option>
<c:forTokens items="paidStatus,partialStatus,unpaidStatus" delims="," var="status"><option value="${status}" ${filter.status() eq status?'selected':''}><spring:message code="catalog.${status}"/></option></c:forTokens></select></div>
</div></c:otherwise></c:choose></section>
<div class="fcms-form-actions"><a class="app-btn btn-neutral" href="<c:url value='/reports/services'/>"><spring:message code="common.cancel"/></a><button type="submit" class="app-btn btn-launch" ${selectedService.ready()?'':'disabled'}><spring:message code="catalog.generate"/></button></div>
</form></c:if>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
