<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<section class="register-full-page erp-table-wrap resource-statuses" data-resource-table="${resourceKey}" data-table-selection="none"
         data-table-page-size="${query.size}" data-table-page-size-options="10 25 50 100">
    <div class="app-table-titlebar">
        <h1><spring:message code="period.title"/></h1>
        <div class="app-table-toolbar">
            <c:if test="${permissions.contains('accounting.setup')}">
                <a class="app-btn btn-launch" href="<c:url value='${baseUrl}/new'/>"><spring:message code="period.new"/></a>
            </c:if>
        </div>
    </div>
    <%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
    <div class="erp-table-scroll">
        <table class="erp-table">
            <thead><tr>
                <c:forTokens items="name:common.name,start:period.startsOn,end:period.endsOn,status:common.status" delims="," var="definition">
                    <c:set var="column" value="${fn:split(definition, ':')}"/>
                    <c:url var="sortUrl" value="${baseUrl}">
                        <c:param name="search" value="${query.search}"/>
                        <c:param name="status" value="${query.status}"/>
                        <c:param name="size" value="${query.size}"/>
                        <c:param name="sort" value="${column[0]}"/>
                        <c:param name="direction" value="${query.sort eq column[0] and query.direction eq 'asc' ? 'desc' : 'asc'}"/>
                    </c:url>
                    <th scope="col" data-table-sort-key="${column[0]}" aria-sort="${query.sort eq column[0] ? (query.direction eq 'asc' ? 'ascending' : 'descending') : 'none'}">
                        <a data-table-sort href="<c:out value='${sortUrl}'/>"><spring:message code="${column[1]}"/></a>
                    </th>
                </c:forTokens>
            </tr></thead>
            <tbody>
            <c:forEach items="${records.rows()}" var="row">
                <c:url var="detailsUrl" value="${baseUrl}/${row.id()}"/>
                <tr>
                    <td><a class="resource-table-id-link" href="${detailsUrl}"><c:out value="${row.name()}"/></a></td>
                    <td data-table-date><c:out value="${appTime:date(row.startsOn())}"/></td>
                    <td data-table-date><c:out value="${appTime:date(row.endsOn())}"/></td>
                    <td><ui:detailStatus state="${row.state()}"/></td>
                </tr>
            </c:forEach>
            <c:if test="${empty records.rows()}">
                <tr data-table-empty><td colspan="4"><span class="resource-table-empty-message"><spring:message code="${not empty query.search or not empty query.status ? 'table.noMatches' : 'common.noRecords'}"/></span></td></tr>
            </c:if>
            </tbody>
        </table>
    </div>
    <%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
</section>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
