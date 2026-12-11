<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="serviceRegister" value="${catalogKind eq 'SERVICE'}"/>
<c:set var="resourceKey" value="catalog-${serviceRegister ? 'services' : catalogKind}-${collection}"/>
<section class="register-full-page erp-table-wrap resource-statuses" data-resource-table="${resourceKey}" data-table-selection="single" data-table-wrap data-table-page-size="${query.size}">
<div class="app-table-titlebar"><h1><spring:message code="${catalogTitle}"/></h1><div class="app-table-toolbar"><c:if test="${permissions.contains('catalog.manage') and (catalogKind ne 'SERVICE' or permissions.contains('accounting.read'))}"><a class="app-btn btn-launch" href="<c:url value='${baseUrl}/new'/>"><spring:message code="${catalogKind eq 'SERVICE' ? 'catalog.createService' : 'catalog.new'}"/></a></c:if></div></div>
<c:set var="hideDateFilters" value="true"/>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
<div class="erp-table-scroll"><table class="erp-table"><thead><tr>
<c:forTokens var="column" items="${serviceRegister ? 'name:common.name,active:catalog.active' : 'name:catalog.nameEn,nameSw:catalog.nameSw,active:catalog.active'}" delims=",">
    <c:set var="field" value="${fn:split(column, ':')}"/>
    <c:url var="sortUrl" value="${baseUrl}">
        <c:param name="sort" value="${field[0]}"/>
        <c:param name="direction" value="${query.sort eq field[0] and query.direction eq 'asc' ? 'desc' : 'asc'}"/>
        <c:param name="search" value="${query.search}"/>
        <c:param name="size" value="${query.size}"/>
    </c:url>
    <th scope="col" data-table-sort-key="${field[0]}" aria-sort="${query.sort eq field[0] ? (query.direction eq 'asc' ? 'ascending' : 'descending') : 'none'}">
        <a data-table-sort href="<c:out value='${sortUrl}'/>"><spring:message code="${field[1]}"/></a>
    </th>
</c:forTokens>
<th data-table-actions-header><spring:message code="common.actions"/></th></tr></thead><tbody>
<c:forEach items="${records.rows()}" var="r">
    <c:url var="detail" value="${catalogKind eq 'TYPE' and permissions.contains('client.read') ? '/clients/'.concat(r.slug()) : baseUrl.concat('/').concat(r.id())}"/>
    <tr>
        <td><a class="resource-table-id-link" href="<c:out value='${detail}'/>"><c:out value="${serviceRegister ? r.label(pageContext.response.locale) : r.nameEn()}"/></a></td>
        <c:if test="${not serviceRegister}"><td><c:out value="${r.nameSw()}"/></td></c:if>
        <td><ui:detailStatus state="${r.active()?'ACTIVE':'INACTIVE'}"/></td>
        <td><a class="app-btn btn-neutral" href="<c:out value='${detail}'/>" data-record-action><spring:message code="catalog.view"/></a></td>
    </tr>
</c:forEach>
<c:if test="${empty records.rows()}"><tr><td colspan="${serviceRegister ? 3 : 4}"><span class="resource-table-empty-message"><spring:message code="${empty query.search?'common.noRecords':'table.noMatches'}"/></span></td></tr></c:if></tbody></table></div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %></section>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>

