<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<c:if test="${not empty adjustment}">
    <c:set var="breadcrumbCurrentText" value="${adjustment.reference()}"/>
    <c:set var="breadcrumbUrl" value="/accounting/vouchers/sms-adjustments"/>
    <c:set var="breadcrumbLabel" value="service.sms.adjustments"/>
    <c:set var="breadcrumbParentAllowed" value="${accountingWorkspace}"/>
    <c:set var="breadcrumbCollection" value="${false}"/>
</c:if>

<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:url var="stockBase" value="/accounting/vouchers/sms-adjustments"/>
<c:if test="${not empty stockForm}"><div class="app-page-header"><h1 class="app-page-title"><spring:message code="service.sms.adjustments"/></h1></div></c:if>
<c:choose>
    <c:when test="${not empty stockForm}">
        <form:form modelAttribute="stockForm" action="${stockBase}" cssClass="fcms-form" data-resource-form-page="true">
            <form:hidden path="requestKey"/><form:hidden path="reversesId"/>
            <section class="erp-resource-section"><h2><spring:message code="common.details"/></h2>
                <div class="fcms-section-body fcms-form-stack">
                    <ui:field path="date" label="common.date" type="date"/>
                    <ui:field path="reference" label="common.reference"/>
                    <ui:field path="units" label="service.sms.unitChange" type="number"/>
                    <ui:field path="reason" label="common.reason"/>
                </div>
            </section>
            <form:errors path="" cssClass="fcms-alert" element="div" role="alert"/>
            <div class="fcms-form-actions"><a class="app-btn btn-neutral" href="${stockBase}"><spring:message code="common.cancel"/></a>
                <button class="app-btn btn-launch" type="submit"><spring:message code="common.submit"/></button></div>
        </form:form>
    </c:when>
    <c:when test="${not empty adjustment}">
        <div class="resource-detail">
        <ui:detailHeader title="${breadcrumbCurrentText}"><c:if test="${adjustment.state() eq 'POSTED' and empty adjustment.reversesId() and adjustment.makerId() ne actorId and permissions.contains('accounting.reverse') and permissions.contains('accounting.write')}">
                    <a class="app-btn btn-neutral" href="${stockBase}/new?reversesId=${adjustment.id()}"><spring:message code="gl.requestReversal"/></a>
                </c:if></ui:detailHeader>
<ui:detailSection label="detail.summary">
<dl class="detail-facts">
    <div><dt><spring:message code="common.reference"/></dt><dd><ui:detailValue value="${adjustment.reference()}" copy="true"/></dd></div>
    <div><dt><spring:message code="common.date"/></dt><dd><ui:detailValue value="${appTime:display(adjustment.date())}"/></dd></div>
    <div><dt><spring:message code="service.sms.unitChange"/></dt><dd><ui:detailValue value="${adjustment.units()}"/></dd></div>
    <div><dt><spring:message code="common.status"/></dt><dd><ui:detailStatus state="${adjustment.state()}"/></dd></div>
    <div><dt><spring:message code="common.reason"/></dt><dd class="detail-multiline"><ui:detailValue value="${adjustment.reason()}"/></dd></div>
</dl>
</ui:detailSection>
        <c:if test="${adjustment.state() eq 'SUBMITTED' and adjustment.makerId() ne actorId and permissions.contains('accounting.review')}">
            <form class="fcms-form" method="post" action="${stockBase}/${adjustment.id()}/review">
                <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
                <div class="fcms-field"><label for="stockReviewReason"><spring:message code="common.reason"/></label>
                    <textarea id="stockReviewReason" name="reason" maxlength="500" required><c:out value="${param.reason}"/></textarea></div>
                <c:if test="${not empty reviewError}"><div class="fcms-alert" role="alert"><spring:message code="${reviewError}"/></div></c:if>
                <div class="fcms-form-actions">
                    <button class="app-btn btn-neutral" name="action" value="reject"><spring:message code="common.reject"/></button>
                    <button class="app-btn btn-launch" name="action" value="post"><spring:message code="gl.post"/></button>
                </div>
            </form>
        </c:if>
        </div>
    </c:when>
    <c:otherwise>
        <section class="register-full-page erp-table-wrap" data-resource-table="sms-adjustments" data-table-selection="none"
                 data-table-page-size="${query.size}" data-table-page-size-options="10 25 50 100">
            <div class="app-table-titlebar"><h1><spring:message code="overview.sms.pending"/></h1>
                <div class="app-table-toolbar"><c:if test="${permissions.contains('accounting.write')}">
                    <a class="app-btn btn-launch" href="${stockBase}/new"><spring:message code="service.sms.adjust"/></a>
                </c:if></div>
            </div>
            <%@ include file="/WEB-INF/jsp/reusableuicomponents/register-filters.jspf" %>
            <div class="erp-table-scroll"><table class="erp-table"><caption class="sr-only"><spring:message code="status.SUBMITTED"/></caption>
                <thead><tr><c:forTokens items="reference:common.reference,date:common.date,units:service.sms.unitChange" delims="," var="definition">
                    <c:set var="col" value="${fn:split(definition, ':')}"/>
                    <c:url var="sortUrl" value="${baseUrl}">
                        <c:param name="search" value="${query.search}"/><c:param name="size" value="${query.size}"/>
                        <c:param name="from" value="${query.from}"/><c:param name="to" value="${query.to}"/>
                        <c:param name="sort" value="${col[0]}"/><c:param name="direction" value="${query.sort eq col[0] and query.direction eq 'asc' ? 'desc' : 'asc'}"/>
                    </c:url>
                    <th scope="col" data-table-sort-key="${col[0]}" aria-sort="${query.sort eq col[0] ? (query.direction eq 'asc' ? 'ascending' : 'descending') : 'none'}"><a data-table-sort href="<c:out value='${sortUrl}'/>"><spring:message code="${col[1]}"/></a></th>
                </c:forTokens></tr></thead>
                <tbody><c:forEach items="${records.rows()}" var="entry"><tr>
                    <td><a class="resource-table-id-link" href="${stockBase}/${entry.id()}"><c:out value="${entry.reference()}"/></a></td>
                    <td><c:out value="${appTime:date(entry.date())}"/></td><td><c:out value="${entry.units()}"/></td>
                </tr></c:forEach>
                <c:if test="${empty records.rows()}"><tr data-table-empty><td colspan="3"><spring:message code="${not empty query.search or not empty query.from or not empty query.to ? 'table.noMatches' : 'common.noRecords'}"/></td></tr></c:if></tbody>
            </table></div>
            <%@ include file="/WEB-INF/jsp/reusableuicomponents/register-pager.jspf" %>
        </section>
    </c:otherwise>
</c:choose>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
