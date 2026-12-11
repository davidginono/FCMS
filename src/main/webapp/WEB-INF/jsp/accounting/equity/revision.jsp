<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<spring:message code="gl.reporting.revision" var="detailHeading"/>
<c:set var="breadcrumbCurrentText" value="${detailHeading} #${revision.id()}"/>
<c:set var="breadcrumbUrl" value="/accounting/statements/layout"/>
<c:set var="breadcrumbLabel" value="equity.layout"/>
<c:set var="breadcrumbCollection" value="${false}"/>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="resource-detail">
<ui:detailHeader title="${breadcrumbCurrentText}"></ui:detailHeader>
<div class="fcms-form-stack"><ui:detailSection label="detail.summary">

<dl class="detail-facts">
    <div><dt><spring:message code="common.status"/></dt><dd><ui:detailStatus state="${revision.state()}"/></dd></div>
    <div><dt><spring:message code="common.reason"/></dt><dd class="detail-multiline"><ui:detailValue value="${revision.reason()}"/></dd></div>
</dl>
<c:choose><c:when test="${revision.kind()=='SETUP'}"><h3><spring:message code="equity.groups"/></h3><c:forEach items="${revision.setup().components()}" var="item"><dl><dt><c:out value="${item.name()}"/> / <c:out value="${item.nameSw()}"/></dt><dd><c:forEach items="${item.accounts()}" var="account">#<c:out value="${account}"/> </c:forEach><c:if test="${item.retained()}"> &mdash; <spring:message code="equity.retained"/></c:if></dd></dl></c:forEach><h3><spring:message code="equity.rows"/></h3><c:forEach items="${revision.setup().movements()}" var="item"><dl><dt><c:out value="${item.name()}"/> / <c:out value="${item.nameSw()}"/></dt><dd><spring:message code="gl.equity.movement.${item.category()}"/></dd></dl></c:forEach></c:when><c:otherwise><dl><dt><spring:message code="gl.journals"/></dt><dd><a class="resource-table-id-link" href="<c:url value='/accounting/journals/${revision.target()}'/>">#<c:out value="${revision.target()}"/></a></dd><dt><spring:message code="equity.movementType"/></dt><dd><spring:message code="gl.equity.movement.${revision.classification().category()}"/> <c:out value="${revision.classification().name()}"/></dd></dl></c:otherwise></c:choose>

</ui:detailSection>
<c:if test="${revision.state()=='PENDING' and revision.maker()!=actorId and permissions.contains('accounting.review')}"><form method="post" action="<c:url value='/accounting/statements/layout/revisions/${revision.id()}'/>" class="fcms-form" data-resource-form-page="true"><input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"><input type="hidden" name="version" value="${revision.version()}"><div class="fcms-field"><label for="reviewReason"><spring:message code="common.reason"/></label><textarea id="reviewReason" name="reason" maxlength="500" required><c:out value="${reason}"/></textarea></div><c:if test="${reviewError}"><div class="fcms-alert" role="alert" tabindex="-1"><spring:message code="error.conflict"/></div></c:if><div class="fcms-form-actions"><button class="app-btn btn-neutral" type="submit" name="approve" value="false"><spring:message code="common.reject"/></button><button class="app-btn btn-launch" type="submit" name="approve" value="true"><spring:message code="common.approve"/></button></div></form></c:if>
</div>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
