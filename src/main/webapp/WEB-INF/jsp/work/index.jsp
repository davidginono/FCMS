<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="header.jspf" %>
<section class="register-full-page erp-table-wrap resource-statuses" data-resource-table="${resourceKey}" data-table-selection="single" data-table-wrap data-table-page-size="${query.size}" data-table-page-size-options="10 25 50 100">
<div class="app-table-titlebar">
<h1>
<spring:message code="${workTitle}" />
</h1>
<c:url var="pdfUrl" value="${baseUrl}/print.pdf">
<c:param name="ownerId" value="${query.ownerId}"/>
<c:param name="clientId" value="${query.clientId}"/>
<c:if test="${kind.name()=='REPORT'}"><c:param name="clientKey" value="${query.clientKey}"/></c:if>
<c:param name="search" value="${query.search}"/>
<c:param name="status" value="${query.status}"/>
<c:param name="from" value="${query.from}"/>
<c:if test="${kind.name()=='TASK'}"><c:param name="dateBasis" value="${query.dateBasis}"/></c:if>
<c:param name="to" value="${query.to}"/>
<c:param name="sort" value="${query.sort}"/>
<c:param name="direction" value="${query.direction}"/>
</c:url>
<a class="app-btn btn-neutral" data-table-export="pdf" href="<c:out value='${pdfUrl}'/>">
<ui:reportExport format="pdf"/>
</a>
<c:if test="${permissions.contains(kind.claim.concat('.write'))}">
<a class="app-btn btn-launch" href="<c:url value='${baseUrl}/new'/>">
<spring:message code="common.create" />
</a>
</c:if>
</div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
<div class="erp-table-scroll">
<table class="erp-table">
<thead>
<tr>
<th data-table-identifier data-table-sort-key="subject" data-table-sort-asc="subject" data-table-sort-desc="subject">
<spring:message code="work.subject" />
</th>
<th data-table-sort-key="owner" data-table-sort-asc="owner" data-table-sort-desc="owner">
<spring:message code="common.staff" />
</th>
<c:if test="${kind.name()=='REPORT'}">
<th><spring:message code="work.activity"/></th>
<th><spring:message code="work.team"/></th>
</c:if>
<c:if test="${kind.name()!='LEAVE'}">
<th data-table-sort-key="client" data-table-sort-asc="client" data-table-sort-desc="client">
<spring:message code="common.client" />
</th>
</c:if>
<th data-table-sort-key="startAt" data-table-sort-asc="startAt" data-table-sort-desc="startAt">
<spring:message code="operational.start" />
</th>
<th data-table-sort-key="endAt" data-table-sort-asc="endAt" data-table-sort-desc="endAt">
<spring:message code="operational.end" />
</th>
<th data-table-sort-key="status" data-table-sort-asc="status" data-table-sort-desc="status">
<spring:message code="common.status" />
</th>
<th data-table-actions-header>
<spring:message code="common.actions" />
</th>
</tr>
</thead>
<tbody>
<c:forEach items="${records.rows()}" var="row">
<tr>
<td>
<a class="resource-table-id-link" href="<c:url value='${baseUrl}/${row.id()}'/>"><c:out value="${row.subject()}"/></a>
</td>
<td>
<c:out value="${row.owner()}" />
</td>
<c:if test="${kind.name()=='REPORT'}">
<td><c:out value="${row.description()}"/></td>
<td><ui:detailValue value="${row.groupMembers()}"/></td>
</c:if>
<c:if test="${kind.name()!='LEAVE'}">
<td><ui:detailValue value="${row.client()}"/></td>
</c:if>
<td data-table-date>
<c:out value="${appTime:display(row.startAt())}" />
</td>
<td data-table-date>
<c:out value="${appTime:display(row.endAt())}" />
</td>
<td>
<ui:detailStatus state="${row.status()}"/>
</td>
<td>
<a class="app-btn btn-neutral" href="<c:url value='${baseUrl}/${row.id()}'/>">
<spring:message code="common.view" />
</a>
</td>
</tr>
</c:forEach>
<c:if test="${empty records.rows()}">
<tr data-table-empty>
<td colspan="${kind.name()=='REPORT' ? 9 : (kind.name()=='LEAVE' ? 6 : 7)}">
<c:set var="filtered" value="${not empty query.search or not empty query.from or not empty query.to or not empty query.status or not empty query.ownerId or not empty query.clientId or not empty query.clientKey}"/>
<span class="resource-table-empty-message"><spring:message code="${filtered ? 'table.noMatches' : 'common.noRecords'}"/></span>
</td>
</tr>
</c:if>
</tbody>
</table>
</div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
</section>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
