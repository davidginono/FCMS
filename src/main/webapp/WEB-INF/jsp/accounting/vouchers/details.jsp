<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<spring:message code="gl.kind.${journal.kind()}" var="detailVoucherKind"/>
<c:set var="detailVoucherNumber" value="${empty voucherHeader ? journal.reference() : voucherHeader.number()}"/>
<c:if test="${empty detailVoucherNumber}"><c:set var="detailVoucherNumber" value="#${journal.id()}"/></c:if>
<c:set var="breadcrumbCurrentText" value="${detailVoucherKind} · ${detailVoucherNumber}"/>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="resource-detail">
<%@ taglib prefix="ui" tagdir="/WEB-INF/tags" %>
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261118-breadcrumbs1'/>">
<c:choose><c:when test="${empty voucherHeader or retiredSource}"><c:url var="voucherPdfUrl" value="/accounting/journals/${journal.id()}/print.pdf"/><c:set var="voucherPrintUrl" value="${voucherPdfUrl}"/></c:when><c:otherwise><c:url var="voucherPdfUrl" value="${baseUrl}/${journal.id()}/pdf"/><c:url var="voucherPrintUrl" value="${baseUrl}/${journal.id()}/print"/></c:otherwise></c:choose>
<ui:detailHeader title="${breadcrumbCurrentText}" voucherKind="${journal.kind()}">
<c:if test="${not empty ledgerReturn}"><c:url var="ledgerBackUrl" value="/accounting/accounts/${ledgerReturn.accountId()}/ledger"><c:param name="from" value="${ledgerReturn.from()}"/><c:param name="to" value="${ledgerReturn.to()}"/></c:url><a class="app-btn btn-neutral" href="<c:out value='${ledgerBackUrl}'/>"><spring:message code="gl.ledger.return"/></a></c:if>
<c:if test="${permissions.contains('accounting.report')}"><ui:detailActions>
<a class="app-btn btn-neutral" target="_blank" rel="noopener" href="${voucherPrintUrl}"><ui:reportExport format="print"/></a>
<a class="app-btn btn-neutral" target="_blank" rel="noopener" href="${voucherPdfUrl}"><ui:reportExport format="pdf"/></a>
</ui:detailActions></c:if>
</ui:detailHeader>
<ui:detailSection label="detail.summary">
<dl class="detail-facts">
    <div><dt><spring:message code="gl.voucherId"/></dt><dd><ui:detailValue value="${detailVoucherNumber}" copy="true"/></dd></div>
    <div><dt><spring:message code="common.date"/></dt><dd><ui:detailValue value="${appTime:date(journal.date())}"/></dd></div>
    <div><dt><spring:message code="common.status"/></dt><dd><ui:detailStatus state="${journal.state()}"/></dd></div>
    <div><dt><spring:message code="voucher.total"/></dt><dd><fmt:formatNumber value="${journal.total()}" minFractionDigits="2" maxFractionDigits="2"/> TZS</dd></div>
    <c:if test="${not empty voucherHeader and journal.reference() ne detailVoucherNumber}"><div><dt><spring:message code="common.reference"/></dt><dd><ui:detailValue value="${journal.reference()}" copy="true"/></dd></div></c:if>
    <c:if test="${not empty voucherHeader.party()}"><div><dt><spring:message code="${journal.kind()=='RECEIPT'?'voucher.receivedFrom':'voucher.paidTo'}"/></dt><dd><ui:detailValue value="${voucherHeader.party()}"/></dd></div></c:if>
    <c:if test="${not empty voucherHeader.clientName()}"><div><dt><spring:message code="common.client"/></dt><dd><ui:detailValue value="${voucherHeader.clientName()}"/></dd></div></c:if>
    <c:if test="${not empty voucherDocument.equity()}"><div><dt><spring:message code="equity.movementType"/></dt><dd><spring:message code="gl.equity.movement.${voucherDocument.equity().category()}"/> <c:out value="${pageContext.response.locale.language=='sw' and not empty voucherDocument.equity().nameSw()?voucherDocument.equity().nameSw():voucherDocument.equity().name()}"/></dd></div></c:if>
</dl>
</ui:detailSection>
<div data-detail-panels>
<div id="detail-document" data-detail-panel="<spring:message code='sales.document'/>">
<%@ include file="document.jspf" %>
</div>
<c:set var="showVoucherTransactions" value="${not empty voucherHeader.activityId()}"/>
<c:forEach items="${voucherRows}" var="transactionRow">
    <c:if test="${not empty transactionRow.activityName() or not empty transactionRow.transactionName()}">
        <c:set var="showVoucherTransactions" value="${true}"/>
    </c:if>
</c:forEach>
<c:if test="${not empty voucherRows and showVoucherTransactions}">
<div id="detail-transactions" data-detail-panel="<spring:message code='voucher.transactions'/>">
<section class="erp-resource-section">
    <h2><spring:message code="voucher.transactions"/></h2>
    <div class="fcms-section-body"><div class="erp-table-scroll"><table class="erp-table">
        <thead><tr><th scope="col"><spring:message code="config.activity"/></th><th scope="col"><spring:message code="config.transaction"/></th><th scope="col"><spring:message code="common.amount"/></th></tr></thead>
        <tbody><c:forEach items="${voucherRows}" var="voucherRow"><tr>
            <td><c:out value="${voucherRow.activityName()}"/></td>
            <td><c:out value="${voucherRow.transactionName()}"/></td>
            <td data-table-number><fmt:formatNumber value="${voucherRow.amount()}" minFractionDigits="2" maxFractionDigits="2"/></td>
        </tr></c:forEach></tbody>
    </table></div></div>
</section>
</div>
</c:if>
<c:if test="${not empty sourceBinding and permissions.contains('finance.gl-source.read')}">
<div id="detail-source" data-detail-panel="<spring:message code='gl.source'/>">
<section class="erp-resource-section"><h2><spring:message code="gl.source"/></h2><div class="fcms-section-body"><a class="resource-table-id-link" href="<c:url value='/accounting/sources/${sourceBinding.kind()}/${sourceBinding.sourceId()}'/>"><spring:message code="gl.source.kind.${sourceBinding.kind()}"/> #<c:out value="${sourceBinding.sourceId()}"/></a></div></section>
</div>
</c:if>
</div>
<c:if test="${not empty actionError}"><div role="alert" class="fcms-alert"><spring:message code="error.conflict"/></div></c:if><c:if test="${not retiredSource and journal.makerId()==actorId and (journal.state()=='DRAFT' or journal.state()=='REJECTED') and permissions.contains('accounting.write')}"><section class="erp-resource-section"><h2><spring:message code="gl.review"/></h2><div class="fcms-section-body"><form method="post" class="fcms-command" action="<c:url value='${actionBase}/actions/submit'/>"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="version" value="${journal.version()}"><button class="app-btn btn-launch" type="submit"><spring:message code="common.submit"/></button></form><c:if test="${journal.kind()!='REVERSAL'}"><form method="post" class="fcms-command" action="<c:url value='${actionBase}/actions/cancel'/>"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="version" value="${journal.version()}"><div class="fcms-field"><label for="cancelReason"><spring:message code="common.reason"/></label><textarea id="cancelReason" name="reason" maxlength="500" required><c:out value="${param.reason}"/></textarea></div><button class="app-btn btn-neutral" type="submit"><spring:message code="common.cancel"/></button></form></c:if></div></section></c:if><c:if test="${not retiredSource and journal.state()=='SUBMITTED' and journal.makerId()!=actorId and sourceReviewAllowed and permissions.contains('accounting.review')}"><section class="erp-resource-section"><h2><spring:message code="gl.review"/></h2><div class="fcms-section-body"><form method="post" class="fcms-command" action="<c:url value='${actionBase}/actions/post'/>"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="version" value="${journal.version()}"><div class="fcms-field"><label for="postReason"><spring:message code="common.reason"/></label><textarea id="postReason" name="reason" maxlength="500" required><c:out value="${param.reason}"/></textarea></div><button class="app-btn btn-launch" type="submit"><spring:message code="gl.post"/></button></form><form method="post" class="fcms-command" action="<c:url value='${actionBase}/actions/reject'/>"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="version" value="${journal.version()}"><div class="fcms-field"><label for="rejectReason"><spring:message code="common.reason"/></label><textarea id="rejectReason" name="reason" maxlength="500" required><c:out value="${param.reason}"/></textarea></div><button class="app-btn btn-neutral" type="submit"><spring:message code="common.reject"/></button></form></div></section></c:if><c:if test="${not retiredSource and journal.state()=='POSTED' and journal.makerId()!=actorId and empty journal.reversedBy() and journal.kind()!='OPENING' and journal.kind()!='REVERSAL' and not journal.sourceLinked() and permissions.contains('accounting.reverse')}"><section class="erp-resource-section"><h2><spring:message code="ledger.reverse"/></h2><div class="fcms-section-body"><form method="post" action="<c:url value='${actionBase}/reverse'/>"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="requestKey" value="${requestKey}"><div class="fcms-field"><label for="reversalDate"><spring:message code="common.date"/></label><input id="reversalDate" name="date" type="date" required></div><div class="fcms-field"><label for="reversalReason"><spring:message code="common.reason"/></label><textarea id="reversalReason" name="reason" maxlength="500" required><c:out value="${param.reason}"/></textarea></div><button type="submit" class="app-btn btn-launch"><spring:message code="gl.requestReversal"/></button></form></div></section></c:if>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
