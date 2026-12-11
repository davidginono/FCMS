<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<c:set var="breadcrumbCurrentText" value="${activity.name()}"/>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="resource-detail">
<%@ taglib prefix="ui" tagdir="/WEB-INF/tags" %>
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261118-breadcrumbs1'/>">
<ui:detailHeader title="${breadcrumbCurrentText}"><a class="app-btn btn-neutral" href="<c:url value='/accounting/config/transactions'><c:param name='activityId' value='${activity.id()}'/></c:url>"><spring:message code="config.transactions"/></a><c:if test="${permissions.contains('accounting.setup')}"><a class="app-btn btn-neutral" href="<c:url value='/accounting/config/activities/${activity.id()}/edit'/>"><spring:message code="common.edit"/></a></c:if></ui:detailHeader>
<ui:detailSection label="detail.summary">
<dl class="detail-facts">
<div><dt><spring:message code="gl.code"/></dt><dd><ui:detailValue value="${activity.code()}" copy="true"/></dd></div><div><dt><spring:message code="common.name"/></dt><dd><c:out value="${activity.name()}"/></dd></div><div><dt><spring:message code="common.description"/></dt><dd class="detail-multiline"><ui:detailValue value="${activity.description()}"/></dd></div><div><dt><spring:message code="common.status"/></dt><dd><ui:detailStatus state="${activity.active()?'ACTIVE':'INACTIVE'}"/></dd></div><div><dt><spring:message code="config.transactions"/></dt><dd><c:out value="${activity.transactions()}"/></dd></div>
</dl>
</ui:detailSection>
<section class="erp-resource-section">
    <h2><spring:message code="config.transactions"/></h2>
    <div class="fcms-section-body">
        <div class="erp-table-scroll"><table class="erp-table">
        <thead><tr><th scope="col"><spring:message code="config.transaction"/></th><th scope="col"><spring:message code="gl.kind"/></th>
            <th scope="col"><spring:message code="gl.mapping.debitAccount"/></th><th scope="col"><spring:message code="gl.mapping.creditAccount"/></th>
            <th scope="col"><spring:message code="common.status"/></th></tr></thead>
        <tbody><c:forEach items="${activityTransactions}" var="row"><tr>
            <td><a class="resource-table-id-link" href="<c:url value='/accounting/config/transactions/${row.id()}'/>"><c:out value="${row.code()}"/> <c:out value="${row.name()}"/></a></td>
            <%@ include file="transaction-pair-cells.jspf" %>
            <td><spring:message code="status.${row.templateState()}"/></td>
        </tr></c:forEach>
        <c:if test="${empty activityTransactions}"><tr><td colspan="5"><spring:message code="common.noRecords"/></td></tr></c:if></tbody>
        </table></div>
    </div>
</section>
<c:if test="${not empty actionError}"><div class="fcms-alert" role="alert"><spring:message code="${actionError}"/></div></c:if>
<c:set var="stateResource" value="${activity}"/><c:set var="stateUrl" value="/accounting/config/activities/${activity.id()}/state"/><%@ include file="/WEB-INF/jsp/accounting/config/state-form.jspf" %>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
