<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="expenses" value="${query.status=='EXPENSES'}"/>
<section class="register-full-page erp-table-wrap ledger-register" data-resource-table="${resourceKey}" data-table-selection="single" data-table-sync-query="true" data-table-page-size="${query.size}" data-table-page-size-options="10 25 50 100">
<div class="app-table-titlebar"><h1><spring:message code="nav.petty"/></h1><div class="app-table-toolbar">
<c:if test="${not empty cashbook.balances() and permissions.contains('accounting.report')}"><c:url var="cashbookPdf" value="/accounting/accounts/${cashbook.account().id()}/ledger/print.pdf"><c:param name="from" value="${query.from}"/><c:param name="to" value="${query.to}"/></c:url><a class="app-btn btn-neutral" href="<c:out value='${cashbookPdf}'/>"><spring:message code="petty.ledgerPdf"/></a></c:if>
<c:if test="${not empty cashbook.balances() and cashbook.account().active() and permissions.contains('workspace.accounting') and permissions.contains('accounting.write')}"><a class="app-btn btn-launch" href="<c:url value='/accounting/vouchers/payments/new?pettyCashExpense=true'/>"><spring:message code="petty.recordExpense"/></a></c:if>
</div></div>
<form method="get" data-table-filter-navigation="workspace" action="<c:url value='${baseUrl}'/>">
<input type="hidden" name="size" value="${query.size}"><input type="hidden" name="sort" value="<c:out value='${query.sort}'/>"><input type="hidden" name="direction" value="${query.direction}">
<label><spring:message code="petty.view"/><select name="status"><option value="EXPENSES" ${expenses?'selected':''}><spring:message code="petty.expenses"/></option><option value="MOVEMENTS" ${not expenses?'selected':''}><spring:message code="petty.movements"/></option></select></label>
<label><spring:message code="common.search"/><input type="search" name="search" value="<c:out value='${query.search}'/>" maxlength="100"></label>
<label><spring:message code="common.from"/><input type="date" name="from" value="${query.from}" max="${today}"></label><label><spring:message code="common.to"/><input type="date" name="to" value="${query.to}" max="${today}"></label>
<button class="app-btn btn-neutral" type="submit"><spring:message code="common.apply"/></button><a class="app-btn btn-neutral" href="<c:url value='${baseUrl}'/>"><spring:message code="common.clear"/></a>
</form>
<div data-table-context-for="${resourceKey}-history"><c:if test="${cashbook.historyPending()>0}"><div class="fcms-alert" role="alert"><spring:message code="petty.historyPending" arguments="${cashbook.historyPending()}"/></div></c:if></div>
<c:choose><c:when test="${empty cashbook.account()}"><div class="fcms-alert" role="alert" data-table-context-for="${resourceKey}"><spring:message code="petty.accountUnavailable"/></div></c:when><c:when test="${not cashbook.booksReady()}"><div class="fcms-alert" role="alert" data-table-context-for="${resourceKey}"><spring:message code="accounting.error.opening"/></div></c:when><c:otherwise>
<dl class="resource-table-totals" data-table-context-for="${resourceKey}">
<div><dt><spring:message code="gl.account"/></dt><dd><c:out value="${cashbook.account().code()}"/> · <c:out value="${cashbook.account().name()}"/></dd></div>
<div><dt><spring:message code="gl.openingBalance"/> · <c:out value="${appTime:date(query.from)}"/></dt><dd><fmt:formatNumber value="${cashbook.balances().opening()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div>
<c:if test="${query.to!=today}"><div><dt><spring:message code="gl.closingBalance"/> · <c:out value="${appTime:date(query.to)}"/></dt><dd><fmt:formatNumber value="${cashbook.balances().closing()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div></c:if>
<div><dt><spring:message code="petty.currentBalance"/> · <c:out value="${appTime:date(today)}"/></dt><dd><fmt:formatNumber value="${cashbook.balances().current()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div>
</dl>
</c:otherwise></c:choose>
<div class="erp-table-scroll"><table class="erp-table"><thead><tr>
<c:set var="pettySortKey" value="date"/><c:set var="pettySortLabel" value="common.date"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="number"/><c:set var="pettySortLabel" value="gl.voucherId"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="reference"/><c:set var="pettySortLabel" value="common.reference"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="party"/><c:set var="pettySortLabel" value="voucher.paidTo"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="accounts"/><c:set var="pettySortLabel" value="petty.counterAccounts"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="description"/><c:set var="pettySortLabel" value="common.description"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="kind"/><c:set var="pettySortLabel" value="gl.kind"/><%@ include file="petty-sort-header.jspf" %>
<c:choose><c:when test="${expenses}"><c:set var="pettySortKey" value="paid"/><c:set var="pettySortLabel" value="petty.paid"/><%@ include file="petty-sort-header.jspf" %></c:when><c:otherwise>
<c:set var="pettySortKey" value="debit"/><c:set var="pettySortLabel" value="petty.received"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="credit"/><c:set var="pettySortLabel" value="petty.paid"/><%@ include file="petty-sort-header.jspf" %>
<c:set var="pettySortKey" value="balance"/><c:set var="pettySortLabel" value="petty.runningBalance"/><%@ include file="petty-sort-header.jspf" %>
</c:otherwise></c:choose>
<th data-table-actions-header><spring:message code="common.actions"/></th></tr></thead><tbody>
<c:forEach items="${records.rows()}" var="row"><tr>
<td data-table-date><c:out value="${appTime:date(row.date())}"/></td>
<td><c:choose><c:when test="${permissions.contains('workspace.accounting')}"><a class="resource-table-id-link" href="<c:url value='${row.href()}'/>"><c:out value="${row.number()}"/></a></c:when><c:otherwise><c:out value="${row.number()}"/></c:otherwise></c:choose></td>
<td><c:out value="${row.reference()}"/></td><td><c:out value="${row.party()}"/></td><td><c:out value="${row.accounts()}"/></td><td><c:out value="${row.description()}"/></td><td><spring:message code="gl.kind.${row.kind()}"/></td>
<c:choose><c:when test="${expenses}"><td data-table-number><fmt:formatNumber value="${row.paid()}" minFractionDigits="2" maxFractionDigits="2"/></td></c:when><c:otherwise>
<td data-table-number><fmt:formatNumber value="${row.debit()}" minFractionDigits="2" maxFractionDigits="2"/></td><td data-table-number><fmt:formatNumber value="${row.credit()}" minFractionDigits="2" maxFractionDigits="2"/></td><td data-table-number><fmt:formatNumber value="${row.balance()}" minFractionDigits="2" maxFractionDigits="2"/></td>
</c:otherwise></c:choose>
<td><c:if test="${permissions.contains('workspace.accounting')}"><a class="app-btn btn-neutral" href="<c:url value='${row.href()}'/>"><spring:message code="common.view"/></a></c:if></td>
</tr></c:forEach>
<c:if test="${empty records.rows()}"><tr data-table-empty><td colspan="${expenses?9:11}"><span class="resource-table-empty-message"><spring:message code="${not empty query.search ? 'table.noMatches' : 'common.noRecords'}"/></span></td></tr></c:if>
</tbody></table></div><%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
</section><%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
