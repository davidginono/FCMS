<%@ tag pageEncoding="UTF-8" body-content="scriptless" %>
<%@ taglib prefix="spring" uri="http://www.springframework.org/tags" %>
<%@ taglib prefix="ui" tagdir="/WEB-INF/tags" %>
<details class="detail-actions" data-detail-actions>
    <summary class="app-btn btn-neutral"><spring:message code="common.actions"/> <ui:navigationCaret/></summary>
    <div class="detail-action-list"><jsp:doBody/></div>
</details>
