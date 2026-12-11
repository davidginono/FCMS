<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<link rel="stylesheet" href="<c:url value='/css/accounting-entry.css?v=20261210'/>"/>
<script defer src="<c:url value='/js/depreciation.js?v=20261210'/>"></script>
<div class="app-page-header"><h1 class="app-page-title"><spring:message code="depreciation.title"/></h1></div>
<c:url var="calculatorUrl" value="/accounting/depreciation"/>
<c:url var="choicesUrl" value="/accounting/depreciation/choices"/>
<form:form modelAttribute="depreciationForm" method="post" action="${calculatorUrl}" cssClass="fcms-form voucher-form"
           data-depreciation-form="true" data-native-navigation="true">
    <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}">
    <form:hidden path="usageBasis"/>
    <ui:detailSection label="depreciation.inputs">
        <div class="voucher-grid">
            <c:forTokens items="cost:depreciation.cost,residualValue:depreciation.residual" delims="," var="definition">
                <c:set var="field" value="${fn:split(definition, ':')}"/>
                <div class="fcms-field">
                    <form:label path="${field[0]}"><spring:message code="${field[1]}"/></form:label>
                    <spring:bind path="depreciationForm.${field[0]}"><form:input path="${field[0]}" inputmode="decimal" maxlength="18" required="required" aria-invalid="${status.error}" aria-describedby="${field[0]}.errors"/></spring:bind>
                    <form:errors path="${field[0]}" id="${field[0]}.errors" cssClass="fcms-error" element="div"/>
                </div>
            </c:forTokens>
            <div class="fcms-field">
                <form:label path="availableOn"><spring:message code="depreciation.availableOn"/></form:label>
                <spring:bind path="depreciationForm.availableOn"><form:input path="availableOn" type="date" required="required" aria-invalid="${status.error}" aria-describedby="availableOn.errors"/></spring:bind>
                <form:errors path="availableOn" id="availableOn.errors" cssClass="fcms-error" element="div"/>
            </div>
            <div class="fcms-field">
                <form:label path="periodId"><spring:message code="depreciation.period"/></form:label>
                <spring:bind path="depreciationForm.periodId">
                    <form:select path="periodId" data-choice-url="${choicesUrl}" aria-invalid="${status.error}" aria-describedby="periodId.errors">
                        <form:option value=""><spring:message code="depreciation.manual"/></form:option>
                        <c:forEach items="${periodOptions}" var="option"><form:option value="${option.id()}"><c:out value="${option.name()}"/></form:option></c:forEach>
                    </form:select>
                </spring:bind>
                <form:errors path="periodId" id="periodId.errors" cssClass="fcms-error" element="div"/>
            </div>
            <div class="fcms-field" data-depreciation-manual>
                <form:label path="valuationDate"><spring:message code="depreciation.valuationDate"/></form:label>
                <spring:bind path="depreciationForm.valuationDate"><form:input path="valuationDate" type="date" aria-invalid="${status.error}" aria-describedby="valuationDate.errors"/></spring:bind>
                <form:errors path="valuationDate" id="valuationDate.errors" cssClass="fcms-error" element="div"/>
            </div>
            <div class="fcms-field">
                <form:label path="method"><spring:message code="depreciation.method"/></form:label>
                <spring:bind path="depreciationForm.method">
                    <form:select path="method" required="required" aria-invalid="${status.error}" aria-describedby="method.errors">
                        <c:forEach items="${methods}" var="method"><form:option value="${method}"><spring:message code="depreciation.method.${method}"/></form:option></c:forEach>
                    </form:select>
                </spring:bind>
                <form:errors path="method" id="method.errors" cssClass="fcms-error" element="div"/>
            </div>
            <c:forTokens items="usefulLife:life:STRAIGHT_LINE REDUCING_BALANCE,annualRate:rate:REDUCING_BALANCE,expectedUnits:expectedUnits:UNITS_OF_PRODUCTION" delims="," var="definition">
                <c:set var="field" value="${fn:split(definition, ':')}"/>
                <div class="fcms-field" data-depreciation-method="${field[2]}">
                    <form:label path="${field[0]}"><spring:message code="depreciation.${field[1]}"/></form:label>
                    <spring:bind path="depreciationForm.${field[0]}">
                        <form:input path="${field[0]}" inputmode="${field[0] eq 'usefulLife' ? 'numeric' : 'decimal'}" maxlength="16" aria-invalid="${status.error}" aria-describedby="${field[0]}.errors"/>
                    </spring:bind>
                    <form:errors path="${field[0]}" id="${field[0]}.errors" cssClass="fcms-error" element="div"/>
                </div>
            </c:forTokens>
        </div>
    </ui:detailSection>
    <c:if test="${not empty usageWindows}">
        <section class="erp-resource-section" data-depreciation-method="UNITS_OF_PRODUCTION"
                 data-depreciation-usage-ready="${not empty calculation.usageBasis() and empty calculation.bookValue()}">
            <h2><spring:message code="depreciation.output"/></h2>
            <div class="fcms-section-body">
                <div class="voucher-grid">
                    <c:forEach items="${usageWindows}" var="window" varStatus="row">
                        <c:set var="quantityPath" value="quantities[${row.index}]"/>
                        <c:set var="quantityId" value="usage-${row.index}"/>
                        <div class="fcms-field">
                            <label for="${quantityId}"><span class="sr-only"><spring:message code="depreciation.actualUnits"/> </span><c:out value="${appTime:date(window.from())}"/> – <c:out value="${appTime:date(window.to())}"/></label>
                            <spring:bind path="depreciationForm.${quantityPath}">
                                <form:input path="${quantityPath}" id="${quantityId}" inputmode="decimal" maxlength="16" aria-invalid="${status.error}" aria-describedby="${quantityId}.errors"/>
                            </spring:bind>
                            <form:errors path="${quantityPath}" id="${quantityId}.errors" cssClass="fcms-error" element="div"/>
                        </div>
                    </c:forEach>
                </div>
                <form:errors path="quantities" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
            </div>
        </section>
    </c:if>
    <form:errors path="" cssClass="fcms-alert" element="div" role="alert" tabindex="-1"/>
    <div class="fcms-form-actions">
        <a class="app-btn btn-neutral" href="${calculatorUrl}"><spring:message code="common.clear"/></a>
        <button class="app-btn btn-launch" type="submit"><spring:message code="depreciation.calculate"/></button>
    </div>
</form:form>
<c:if test="${not empty calculation.rows()}">
    <section class="erp-resource-section">
        <h2 id="depreciation-schedule" tabindex="-1"><spring:message code="depreciation.schedule"/></h2>
        <div class="fcms-section-body">
            <dl class="fcms-details">
                <div><dt><spring:message code="depreciation.valuationDate"/></dt><dd><c:out value="${appTime:date(calculation.cutoff())}"/></dd></div>
                <div><dt><spring:message code="depreciation.bookValue"/></dt><dd><fmt:formatNumber value="${calculation.bookValue()}" minFractionDigits="2" maxFractionDigits="2"/></dd></div>
            </dl>
            <div class="erp-table-scroll" role="region" tabindex="0" aria-labelledby="depreciation-schedule">
                <table class="erp-table">
                    <thead><tr>
                        <th scope="col"><spring:message code="common.from"/></th>
                        <th scope="col"><spring:message code="common.to"/></th>
                        <th scope="col"><spring:message code="depreciation.openingValue"/></th>
                        <th scope="col"><spring:message code="depreciation.charge"/></th>
                        <th scope="col"><spring:message code="depreciation.accumulated"/></th>
                        <th scope="col"><spring:message code="depreciation.closingValue"/></th>
                    </tr></thead>
                    <tbody>
                    <c:forEach items="${calculation.rows()}" var="row">
                        <tr>
                            <td><c:out value="${appTime:date(row.window().from())}"/></td>
                            <td><c:out value="${appTime:date(row.window().to())}"/></td>
                            <td><fmt:formatNumber value="${row.opening()}" minFractionDigits="2" maxFractionDigits="2"/></td>
                            <td><fmt:formatNumber value="${row.depreciation()}" minFractionDigits="2" maxFractionDigits="2"/></td>
                            <td><fmt:formatNumber value="${row.accumulated()}" minFractionDigits="2" maxFractionDigits="2"/></td>
                            <td><fmt:formatNumber value="${row.closing()}" minFractionDigits="2" maxFractionDigits="2"/></td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>
            </div>
        </div>
    </section>
</c:if>
<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
