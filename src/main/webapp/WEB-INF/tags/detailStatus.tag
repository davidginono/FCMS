<%@ tag pageEncoding="UTF-8" body-content="empty" %>
<%@ attribute name="state" required="true" type="java.lang.String" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<c:set var="statusCode" value="${fn:toUpperCase(state)}"/>
<c:set var="statusToken" value="|${statusCode}|"/>
<c:choose>
    <c:when test="${fn:contains('|ACTIVE|APPROVED|COMPLETED|OPENING_COVERED|PAID|POSTED|READY|YES|', statusToken)}"><c:set var="tone" value="success"/></c:when>
    <c:when test="${fn:contains('|FAILED|REJECTED|', statusToken)}"><c:set var="tone" value="error"/></c:when>
    <c:when test="${fn:contains('|BOOKS_PENDING|INCOMPLETE|PERIOD_REQUIRED|UNPAID|UNMAPPED|UNVERIFIED|UNCONFIGURED|SETUP_REQUIRED|WAITING_ORIGINAL|', statusToken)}"><c:set var="tone" value="warning"/></c:when>
    <c:when test="${fn:contains('|IN_PROGRESS|OPEN|PENDING|QUEUED|RUNNING|SUBMITTED|', statusToken)}"><c:set var="tone" value="info"/></c:when>
    <c:otherwise><c:set var="tone" value="neutral"/></c:otherwise>
</c:choose>
<c:choose>
    <c:when test="${empty state}"><span class="detail-empty">—</span></c:when>
    <c:otherwise>
        <span class="detail-status" data-resource-status="<c:out value='${statusCode}'/>" data-tone="${tone}">
            <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">
                <c:choose>
                    <c:when test="${tone eq 'warning'}"><path d="M8 2 15 14H1Z M8 6v3.5m0 2v.1"/></c:when>
                    <c:otherwise>
                        <circle cx="8" cy="8" r="6.25"/>
                        <c:choose>
                            <c:when test="${tone eq 'success'}"><path d="m5 8 2 2 4-4"/></c:when>
                            <c:when test="${tone eq 'error'}"><path d="m6 6 4 4m0-4-4 4"/></c:when>
                            <c:when test="${tone eq 'info'}"><path d="M8 5v3l2 1"/></c:when>
                            <c:otherwise><path d="M5.5 8h5"/></c:otherwise>
                        </c:choose>
                    </c:otherwise>
                </c:choose>
            </svg>
            <spring:message code="status.${statusCode}" text="${state}" htmlEscape="true"/>
        </span>
    </c:otherwise>
</c:choose>
