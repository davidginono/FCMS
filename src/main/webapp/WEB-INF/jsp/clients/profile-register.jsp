<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/shared/header.jspf" %>
<c:set var="resourceKey" value="client-profile-${profileCategory.slug()}"/>
<c:set var="baseUrl" value="${profileCategory.route()}"/>

<section class="register-full-page erp-table-wrap" data-resource-table="${resourceKey}" data-table-selection="single" data-table-wrap
        data-table-page-size="${query.size}" data-table-page-size-options="10 25 50 100">
    <div class="app-table-titlebar">
        <h1><c:out value="${typeLabel}"/></h1>
        <div class="app-table-toolbar">
            <c:if test="${not empty setupFeesUrl}">
                <a class="app-btn btn-neutral" href="<c:url value='${setupFeesUrl}'/>"><spring:message code="client.profile.setupFees"/></a>
            </c:if>
            <c:if test="${permissions.contains('client.import') and permissions.contains('client.write')}"><a class="app-btn btn-neutral" href="<c:url value='${baseUrl}/import'/>"><spring:message code="import.action"/></a></c:if>
            <c:if test="${permissions.contains('client.export')}">
                <c:forTokens items="print,pdf,excel" delims="," var="format">
                    <c:url var="exportUrl" value="${baseUrl}/${format eq 'print' ? 'print' : (format eq 'excel' ? 'export.xlsx' : 'print.pdf')}">
                        <c:if test="${not empty query.region}"><c:param name="region" value="${query.region}"/></c:if>
                        <c:param name="search" value="${query.search}"/>
                        <c:param name="sort" value="${query.sort}"/>
                        <c:param name="direction" value="${query.direction}"/>
                        <c:if test="${not empty financialYearId}"><c:param name="financialYearId" value="${financialYearId}"/></c:if>
                        <c:if test="${not empty paymentStatusId}"><c:param name="paymentStatusId" value="${paymentStatusId}"/></c:if>
                    </c:url>
                    <a class="app-btn btn-neutral" data-table-export="${format}" <c:if test="${format eq 'print'}"> data-client-print</c:if> href="<c:out value='${exportUrl}'/>"><ui:reportExport format="${format}"/></a>
                </c:forTokens>
            </c:if>
            <c:if test="${permissions.contains('catalog.manage')}">
                <a class="app-btn btn-neutral" href="<c:url value='/catalog/client-types/${definitionId}/edit'/>"><spring:message code="catalog.editType"/></a>
                <a class="app-btn btn-neutral" href="<c:url value='/catalog/client-types/${definitionId}/fields'/>"><spring:message code="catalog.manageFields"/></a>
            </c:if>
            <c:if test="${permissions.contains('client.write')}"><a class="app-btn btn-launch" href="<c:url value='${baseUrl}/new'/>"><spring:message code="client.profile.add"/></a></c:if>
        </div>
    </div>
    <c:if test="${permissions.contains('client.export')}">
        <div class="fcms-alert" data-message-type="error" data-client-print-error role="alert" hidden>
            <spring:message code="client.profile.printFailed"/>
        </div>
    </c:if>
    <form method="get" action="<c:url value='${baseUrl}'/>">
        <label for="profileSearch"><spring:message code="common.search"/>
            <input id="profileSearch" type="search" name="search" value="<c:out value='${query.search}'/>" maxlength="100">
        </label>
        <label for="profileRegion"><spring:message code="client.region"/>
            <input id="profileRegion" type="search" name="region" value="<c:out value='${query.region}'/>" maxlength="100">
        </label>
        <input type="hidden" name="sort" value="<c:out value='${query.sort}'/>">
        <input type="hidden" name="direction" value="${query.direction}">
        <input type="hidden" name="size" value="${query.size}">
        <c:if test="${not empty financialYearId}"><input type="hidden" name="financialYearId" value="${financialYearId}"></c:if>
        <c:if test="${not empty paymentStatusId}"><input type="hidden" name="paymentStatusId" value="${paymentStatusId}"></c:if>
        <button class="app-btn btn-neutral" type="submit"><spring:message code="common.apply"/></button>
        <a class="app-btn btn-neutral" href="<c:url value='${baseUrl}'/>"><spring:message code="common.clear"/></a>
    </form>
    <div class="erp-table-scroll"><table class="erp-table">
        <thead><tr>
            <c:forTokens items="name:common.name,entryDate:client.profile.joined,region:client.region,contract:client.contract,memberCount:client.profile.members,contacts:client.profile.contacts,number:client.profile.number" delims="," var="definition">
                <c:set var="column" value="${fn:split(definition, ':')}"/>
                <c:url var="sortUrl" value="${baseUrl}">
                    <c:if test="${not empty query.region}"><c:param name="region" value="${query.region}"/></c:if>
                    <c:param name="search" value="${query.search}"/><c:param name="size" value="${query.size}"/>
                    <c:if test="${not empty financialYearId}"><c:param name="financialYearId" value="${financialYearId}"/></c:if>
                    <c:if test="${not empty paymentStatusId}"><c:param name="paymentStatusId" value="${paymentStatusId}"/></c:if>
                    <c:param name="sort" value="${column[0]}"/><c:param name="direction" value="${query.sort eq column[0] and query.direction eq 'asc' ? 'desc':'asc'}"/>
                </c:url>
                <th data-table-sort-key="${column[0]}" aria-sort="${query.sort eq column[0] ? (query.direction eq 'asc' ? 'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value='${sortUrl}'/>"><spring:message code="${column[1]}"/></a></th>
            </c:forTokens>
            <c:forEach items="${fields}" var="f"><c:set var="sortField" value="field_${f.id()}"/>
                <c:url var="fieldSort" value="${baseUrl}"><c:param name="sort" value="${sortField}"/><c:param name="direction" value="${query.sort eq sortField and query.direction eq 'asc'?'desc':'asc'}"/><c:param name="region" value="${query.region}"/><c:param name="search" value="${query.search}"/><c:param name="size" value="${query.size}"/>
                <c:if test="${not empty financialYearId}"><c:param name="financialYearId" value="${financialYearId}"/></c:if><c:if test="${not empty paymentStatusId}"><c:param name="paymentStatusId" value="${paymentStatusId}"/></c:if></c:url>
                <th aria-sort="${query.sort eq sortField?(query.direction eq 'asc'?'ascending':'descending'):'none'}"><a data-table-sort href="<c:out value='${fieldSort}'/>"><c:out value="${f.label(pageContext.response.locale)}"/></a></th></c:forEach>
            <th data-table-actions-header><spring:message code="common.actions"/></th>
        </tr></thead>
        <tbody>
            <c:forEach items="${records.rows()}" var="profile">
                <c:set var="detail" value="${baseUrl}/${profile.id()}"/>
                <tr>
                    <td><a class="resource-table-id-link" href="<c:url value='${detail}'/>"><c:out value="${profile.name()}"/></a></td>
                    <td data-table-date><c:choose><c:when test="${empty profile.entryDate()}"><spring:message code="client.profile.unknownDate"/></c:when><c:otherwise><c:out value="${appTime:display(profile.entryDate())}"/></c:otherwise></c:choose></td>
                    <td><c:out value="${profile.region()}"/></td>
                    <td><c:if test="${not empty profile.contractStatus()}"><spring:message code="client.profile.contract.${profile.contractStatus()}"/> · </c:if><spring:message code="${profile.attached() ? 'client.profile.attached':'client.profile.noAttachment'}"/></td>
                    <td data-table-number><c:out value="${profile.memberCount()}"/></td>
                    <td><c:out value="${profile.contactName()}"/><c:if test="${not empty profile.phone()}"><div><c:out value="${profile.phone()}"/></div></c:if><c:if test="${not empty profile.email()}"><div><c:out value="${profile.email()}"/></div></c:if></td>
                    <td><c:out value="${profile.number()}"/></td>
                    <c:forEach items="${fields}" var="f"><td><c:out value="${profile.values().get(f.id().toString())}"/></td></c:forEach>
                    <td>
                        <a class="app-btn btn-neutral" href="<c:url value='${detail}'/>"><spring:message code="common.view"/></a>
                        <c:if test="${permissions.contains('client.write')}">
                            <a class="app-btn btn-neutral" href="<c:url value='${baseUrl}/${profile.id()}/edit'/>"><spring:message code="common.edit"/></a>
                            <a class="app-btn btn-neutral" href="<c:url value='${baseUrl}/${profile.id()}/contract/edit'/>"><spring:message code="client.updateContract"/></a>
                        </c:if>
                        <c:if test="${profile.attached()}"><a class="app-btn btn-neutral" href="<c:url value='${detail}/contract'/>"><spring:message code="client.contract"/></a></c:if>
                    </td>
                </tr>
            </c:forEach>
            <c:if test="${empty records.rows()}"><tr><td colspan="${8+fn:length(fields)}"><span class="resource-table-empty-message"><spring:message code="common.noRecords"/></span></td></tr></c:if>
        </tbody>
    </table></div>
    <div data-table-pagination data-page="${query.page}" data-table-for="${resourceKey}">
        <c:forEach begin="0" end="1" var="side">
            <c:if test="${(side eq 0 and query.page gt 0) or (side eq 1 and records.hasNext())}">
                <c:url var="pageUrl" value="${baseUrl}">
                    <c:if test="${not empty query.region}"><c:param name="region" value="${query.region}"/></c:if>
                    <c:param name="search" value="${query.search}"/><c:param name="size" value="${query.size}"/>
                    <c:param name="sort" value="${query.sort}"/><c:param name="direction" value="${query.direction}"/>
                    <c:param name="page" value="${query.page + (side eq 0 ? -1 : 1)}"/>
                    <c:if test="${not empty financialYearId}"><c:param name="financialYearId" value="${financialYearId}"/></c:if>
                    <c:if test="${not empty paymentStatusId}"><c:param name="paymentStatusId" value="${paymentStatusId}"/></c:if>
                </c:url>
                <a data-page-direction="${side eq 0 ? 'previous':'next'}" href="<c:out value='${pageUrl}'/>"><spring:message code="${side eq 0 ? 'common.previous':'common.next'}"/></a>
            </c:if>
        </c:forEach>
    </div>
</section>

<%@ include file="/WEB-INF/jsp/shared/footer.jspf" %>
