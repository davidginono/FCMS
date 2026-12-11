<%@ tag pageEncoding="UTF-8" body-content="scriptless" %>
<%@ attribute name="title" required="true" type="java.lang.String" %>
<%@ attribute name="voucherKind" required="false" type="java.lang.String" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<div class="app-page-header detail-header"<c:if test="${not empty voucherKind}"> data-voucher-kind="<c:out value="${voucherKind}"/>"</c:if>>
    <h1 class="app-page-title"><c:out value="${title}"/></h1>
    <div class="app-actions detail-header-actions"><jsp:doBody/></div>
</div>
