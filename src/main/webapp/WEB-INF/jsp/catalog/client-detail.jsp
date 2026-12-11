<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<div class="resource-detail"><ui:detailHeader title="${profile.name()}"><c:if test="${profile.attached()}"><a class="app-btn btn-neutral" href="<c:url value='/clients/${type.slug()}/${profile.id()}/contract'/>"><spring:message code="client.contract"/></a></c:if>
<c:if test="${permissions.contains('client.write')}"><a class="app-btn btn-neutral" href="<c:url value='/clients/${type.slug()}/${profile.id()}/contract/edit'/>"><spring:message code="client.updateContract"/></a></c:if><c:if test="${permissions.contains('client.write')}"><a class="app-btn btn-neutral" href="<c:url value='/clients/${type.slug()}/${profile.id()}/edit'/>"><spring:message code="common.edit"/></a></c:if></ui:detailHeader>
<section class="erp-resource-section"><h2><spring:message code="catalog.profile"/></h2><div class="fcms-section-body"><dl class="detail-facts">
<div><dt><spring:message code="client.profile.number"/></dt><dd><c:out value="${profile.number()}"/></dd></div>
<div><dt><spring:message code="client.region"/></dt><dd><c:out value="${profile.region()}"/></dd></div>
<div><dt><spring:message code="client.profile.joined"/></dt><dd><ui:detailValue value="${appTime:date(profile.entryDate())}"/></dd></div>
<div><dt><spring:message code="client.profile.contactName"/></dt><dd><c:out value="${profile.contactName()}"/></dd></div>
<div><dt><spring:message code="client.profile.phone"/></dt><dd><c:out value="${profile.phone()}"/></dd></div>
<div><dt><spring:message code="client.profile.email"/></dt><dd><c:out value="${profile.email()}"/></dd></div>
<div><dt><spring:message code="client.profile.members"/></dt><dd><c:out value="${profile.memberCount()}"/></dd></div>
<div><dt><spring:message code="client.operationalStatus"/></dt><dd><ui:detailStatus state="${profile.operationalStatus()}"/></dd></div>
<c:forEach items="${fields}" var="f"><div><dt><c:out value="${f.label(pageContext.response.locale)}"/></dt><dd><c:out value="${values.get(f.id().toString())}"/></dd></div></c:forEach></dl></div></section>
</div>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>

