<%@ tag pageEncoding="UTF-8" body-content="scriptless" %>
<%@ attribute name="label" required="true" type="java.lang.String" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<section class="erp-resource-section detail-section">
    <h2><spring:message code="${label}"/></h2>
    <div class="fcms-section-body"><jsp:doBody/></div>
</section>
