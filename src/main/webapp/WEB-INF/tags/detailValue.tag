<%@ tag pageEncoding="UTF-8" body-content="empty" %>
<%@ attribute name="value" required="true" type="java.lang.String" %>
<%@ attribute name="copy" required="false" type="java.lang.Boolean" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:choose>
    <c:when test="${empty value}"><span class="detail-empty">—</span></c:when>
    <c:when test="${copy}"><span data-detail-copy-value><c:out value="${value}"/></span></c:when>
    <c:otherwise><c:out value="${value}"/></c:otherwise>
</c:choose>
