<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<section class="register-full-page erp-table-wrap" data-resource-table="${resourceKey}" data-table-selection="single" data-table-page-size="${query.size}" data-table-page-size-options="10 25 50 100">
<div class="app-table-titlebar"><h1><spring:message code="client.accounts.title"/></h1><div class="app-table-toolbar">
<c:if test="${permissions.contains('client.accounts.configure')}"><a class="app-btn btn-launch" href="<c:url value='/accounting/config/transactions/client-finance/new'><c:param name='category' value='${clientAccountCategory}'/></c:url>"><spring:message code="client.accounts.propose"/></a></c:if>
</div></div>
<%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
<div class="erp-table-scroll"><table class="erp-table"><thead><tr>
<th scope="col" data-table-sort-key="id"><spring:message code="common.reference"/></th>
<th scope="col" data-table-sort-key="field"><spring:message code="client.accounts.field"/></th>
<th scope="col" data-table-sort-key="transaction"><spring:message code="config.transaction"/></th>
<th scope="col" data-table-sort-key="debit"><spring:message code="gl.mapping.debitAccount"/></th>
<th scope="col" data-table-sort-key="credit"><spring:message code="gl.mapping.creditAccount"/></th>
<th scope="col" data-table-sort-key="status"><spring:message code="common.status"/></th>
<th scope="col" data-table-sort-key="maker"><spring:message code="gl.maker"/></th>
<th scope="col" data-table-sort-key="date"><spring:message code="gl.mapping.createdAt"/></th>
<th data-table-actions-header><spring:message code="common.actions"/></th>
</tr></thead><tbody>
<c:forEach items="${records.rows()}" var="row"><tr>
<td><a class="resource-table-id-link" href="<c:url value='/accounting/config/transactions/client-finance/${row.id()}'/>"><c:out value="${row.id()}"/></a></td>
<td><spring:message code="client.accounts.field.${row.field()}" text="${row.field()}"/></td><td><c:out value="${row.transaction()}"/></td>
<td><c:choose><c:when test="${empty row.debit()}"><spring:message code="common.notAvailable"/></c:when><c:otherwise><c:out value="${row.debit()}"/></c:otherwise></c:choose></td><td><c:choose><c:when test="${empty row.credit()}"><spring:message code="common.notAvailable"/></c:when><c:otherwise><c:out value="${row.credit()}"/></c:otherwise></c:choose></td>
<td><spring:message code="status.${row.state()}"/></td><td><c:out value="${row.maker()}"/></td><td><c:out value="${appTime:display(row.createdAt())}"/></td>
<td><a class="app-btn btn-neutral" href="<c:url value='/accounting/config/transactions/client-finance/${row.id()}'/>"><spring:message code="common.view"/></a></td>
</tr></c:forEach><c:if test="${empty records.rows()}"><tr><td colspan="9"><spring:message code="common.noRecords"/></td></tr></c:if>
</tbody></table></div><%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
</section>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
