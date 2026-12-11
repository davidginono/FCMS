<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:url var="detailUrl" value="/accounting/config/periods/${period.id()}"/>
<ui:detailHeader title="${period.name()}">
    <c:if test="${period.state() eq 'DRAFT' and permissions.contains('accounting.setup')}">
        <a class="app-btn btn-neutral" href="${detailUrl}/edit"><spring:message code="period.edit"/></a>
        <a class="app-btn btn-launch" href="${detailUrl}/open"><spring:message code="period.open"/></a>
    </c:if>
    <c:if test="${period.state() ne 'DRAFT'}">
        <c:url var="valuationUrl" value="/accounting/depreciation"><c:param name="periodId" value="${period.id()}"/></c:url>
        <a class="app-btn btn-neutral" href="${valuationUrl}"><spring:message code="period.useEndDate"/></a>
    </c:if>
    <c:if test="${period.state() eq 'OPEN' and pastEnd and permissions.contains('accounting.period.close')}">
        <a class="app-btn btn-neutral" href="${detailUrl}/close"><spring:message code="period.close"/></a>
    </c:if>
</ui:detailHeader>
<ui:detailSection label="common.details">
    <%@ include file="facts.jspf" %>
</ui:detailSection>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
