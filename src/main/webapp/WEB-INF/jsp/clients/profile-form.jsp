<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="profileTitle" value="${empty clientId ? 'client.profile.create' : 'common.edit'}"/>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="${profileTitle}"/></h1></div>
<c:url var="profileAction" value="${formAction}"/>
<c:url var="profileCancel" value="${profileCategory.route()}"/>
<form:form modelAttribute="profileForm" action="${profileAction}" enctype="multipart/form-data" cssClass="fcms-form client-profile-form" data-resource-form-page="true" data-resource-create="${empty clientId ? 'true' : null}">
    <form:hidden path="version"/><form:hidden path="revision"/>
    <%@ include file="/WEB-INF/jsp/catalog/fields.jspf" %>
    <section class="erp-resource-section" aria-labelledby="profile-details">
        <h2 id="profile-details"><spring:message code="client.profile.details"/></h2>
        <div class="fcms-section-body client-profile-fields">
            <c:if test="${not empty clientNumber}">
                <div class="fcms-field"><span><spring:message code="client.profile.number"/></span><c:out value="${clientNumber}"/></div>
            </c:if>
            <div class="fcms-field"><label for="name"><spring:message code="common.name"/></label><form:input path="name" maxlength="255" required="required"/><form:errors path="name" cssClass="fcms-error"/></div>
            <div class="fcms-field"><label for="entryDate"><spring:message code="client.profile.joined"/></label>
                <c:choose><c:when test="${entryDateOptional}">
                    <form:input path="entryDate" type="date" aria-describedby="entryDate-current"/>
                    <span id="entryDate-current"><spring:message code="client.profile.unknownDate"/></span>
                </c:when><c:otherwise><form:input path="entryDate" type="date" required="required"/></c:otherwise></c:choose>
                <form:errors path="entryDate" cssClass="fcms-error"/>
            </div>
            <div class="fcms-field"><label for="region"><spring:message code="client.region"/></label><form:input path="region" maxlength="255" required="required"/><form:errors path="region" cssClass="fcms-error"/></div>
            <div class="fcms-field"><label for="memberCount"><spring:message code="client.profile.members"/></label><form:input path="memberCount" type="number" min="0" max="2147483647" step="1"/><form:errors path="memberCount" cssClass="fcms-error"/></div>
            <c:if test="${not empty clientId}">
                <div class="fcms-field"><label for="operationalStatus"><spring:message code="client.operationalStatus"/></label>
                    <form:select path="operationalStatus"><form:option value="ACTIVE"><spring:message code="status.ACTIVE"/></form:option><form:option value="INACTIVE"><spring:message code="status.INACTIVE"/></form:option></form:select>
                    <form:errors path="operationalStatus" cssClass="fcms-error"/>
                </div>
            </c:if>
        </div>
    </section>
    <section class="erp-resource-section" aria-labelledby="profile-contacts">
        <h2 id="profile-contacts"><spring:message code="client.profile.contacts"/></h2>
        <div class="fcms-section-body client-profile-fields">
            <div class="fcms-field"><label for="contactName"><spring:message code="client.profile.contactName"/></label><form:input path="contactName" maxlength="150"/><form:errors path="contactName" cssClass="fcms-error"/></div>
            <div class="fcms-field"><label for="contactPhone"><spring:message code="client.profile.phone"/></label><form:input path="contactPhone" type="tel" maxlength="40"/><form:errors path="contactPhone" cssClass="fcms-error"/></div>
            <div class="fcms-field"><label for="contactEmail"><spring:message code="client.profile.email"/></label><form:input path="contactEmail" type="email" maxlength="190"/><form:errors path="contactEmail" cssClass="fcms-error"/></div>
        </div>
    </section>
    <section class="erp-resource-section" aria-labelledby="profile-contract">
        <h2 id="profile-contract"><spring:message code="client.contract"/></h2>
        <div class="fcms-section-body client-profile-fields">
            <div class="fcms-field"><label for="contractStatus"><spring:message code="client.profile.contractStatus"/></label>
                <form:select path="contractStatus">
                    <c:if test="${not empty clientId}"><form:option value="" label="—"/></c:if>
                    <c:forTokens items="PENDING,SIGNED,EXPIRED" delims="," var="contractState">
                        <form:option value="${contractState}"><spring:message code="client.profile.contract.${contractState}"/></form:option>
                    </c:forTokens>
                </form:select>
                <form:errors path="contractStatus" cssClass="fcms-error"/>
            </div>
            <c:if test="${empty clientId}">
                <div class="fcms-field"><label for="contractUpload"><spring:message code="client.profile.contractFile"/></label>
                    <input id="contractUpload" name="contractUpload" type="file" accept="application/pdf,.pdf" aria-invalid="${not empty contractError}" <c:if test="${not empty contractError}">aria-describedby="contractError"</c:if>>
                    <c:if test="${not empty contractError}"><span id="contractError" class="fcms-error"><spring:message code="${contractError}"/></span></c:if>
                </div>
            </c:if>
        </div>
    </section>
    <form:errors path="" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
    <div class="fcms-form-actions">
        <a class="app-btn btn-neutral" href="${profileCancel}"><spring:message code="common.cancel"/></a>
        <button class="app-btn btn-launch" type="submit"><spring:message code="${empty clientId ? 'client.profile.create' : 'common.save'}"/></button>
    </div>
</form:form>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
