<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="resourceKey" value="catalog-${catalogKind}-${collection}"/>
<section class="register-full-page erp-table-wrap resource-statuses" data-resource-table="${resourceKey}" data-table-selection="single" data-table-wrap data-table-page-size="${query.size}">
<div class="app-table-titlebar"><h1><spring:message code="${catalogTitle}"/></h1><div class="app-table-toolbar"><c:if test="${permissions.contains('catalog.manage') and (catalogKind ne 'SERVICE' or permissions.contains('accounting.read'))}"><a class="app-btn btn-launch" href="<c:url value='${baseUrl}/new'/>"><spring:message code="${catalogKind eq 'SERVICE' ? 'catalog.createService' : 'catalog.new'}"/></a></c:if></div></div>
<c:set var="hideDateFilters" value="true"/>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
<div class="erp-table-scroll"><table class="erp-table"><thead><tr>
<c:url var="sortUrl" value="${baseUrl}"><c:param name="sort" value="name"/><c:param name="direction" value="${query.sort eq 'name' and query.direction eq 'asc'?'desc':'asc'}"/><c:param name="search" value="${query.search}"/></c:url><th aria-sort="${query.sort eq 'name'?(query.direction eq 'asc'?'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value="${sortUrl}"/>"><spring:message code="catalog.nameEn"/></a></th>
<c:url var="sortUrl" value="${baseUrl}"><c:param name="sort" value="nameSw"/><c:param name="direction" value="${query.sort eq 'nameSw' and query.direction eq 'asc'?'desc':'asc'}"/><c:param name="search" value="${query.search}"/></c:url><th aria-sort="${query.sort eq 'nameSw'?(query.direction eq 'asc'?'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value="${sortUrl}"/>"><spring:message code="catalog.nameSw"/></a></th>
<c:url var="sortUrl" value="${baseUrl}"><c:param name="sort" value="active"/><c:param name="direction" value="${query.sort eq 'active' and query.direction eq 'asc'?'desc':'asc'}"/><c:param name="search" value="${query.search}"/></c:url><th aria-sort="${query.sort eq 'active'?(query.direction eq 'asc'?'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value="${sortUrl}"/>"><spring:message code="catalog.active"/></a></th>
<th data-table-actions-header><spring:message code="common.actions"/></th></tr></thead><tbody>
<c:forEach items="${records.rows()}" var="r"><c:url var="detail" value="${catalogKind eq 'TYPE' and permissions.contains('client.read') ? '/clients/'.concat(r.slug()) : baseUrl.concat('/').concat(r.id())}"/><tr><td><a class="resource-table-id-link" href="${detail}"><c:out value="${r.nameEn()}"/></a></td><td><c:out value="${r.nameSw()}"/></td><td><ui:detailStatus state="${r.active()?'ACTIVE':'INACTIVE'}"/></td><td><a class="app-btn btn-neutral" href="${detail}" data-record-action><spring:message code="catalog.view"/></a></td></tr></c:forEach>
<c:if test="${empty records.rows()}"><tr><td colspan="4"><span class="resource-table-empty-message"><spring:message code="${empty query.search?'common.noRecords':'table.noMatches'}"/></span></td></tr></c:if></tbody></table></div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %></section>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>

