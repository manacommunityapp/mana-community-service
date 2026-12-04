package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationCampusService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/education/institutions/{institutionId}/campus")
@RequiredArgsConstructor
public class EducationCampusController {
    private final EducationCampusService service;

    @PostMapping("/library/books") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> addBook(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createBook(a,institutionId,b);}
    @GetMapping("/library/books") public List<Map<String,Object>> books(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.books(a,institutionId);}
    @PostMapping("/library/books/{bookId}/loans") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> loan(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long bookId,@RequestBody Map<String,Object>b){return service.issueBook(a,institutionId,bookId,((Number)b.get("studentId")).longValue(),b);}
    @PostMapping("/library/loans/{loanId}/return") public Map<String,Object> returnBook(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long loanId){return service.returnBook(a,institutionId,loanId);}

    @PostMapping("/hostel/rooms") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> room(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createRoom(a,institutionId,b);}
    @PostMapping("/hostel/rooms/{roomId}/allocations") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> allocate(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long roomId,@RequestBody Map<String,Object>b){return service.allocateBed(a,institutionId,roomId,((Number)b.get("studentId")).longValue());}
    @PostMapping("/hostel/allocations/{allocationId}/release") public Map<String,Object> release(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long allocationId){return service.releaseBed(a,institutionId,allocationId);}
    @GetMapping("/hostel/branches/{branchId}/rooms") public List<Map<String,Object>> rooms(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long branchId){return service.hostelRooms(a,institutionId,branchId);}
    @GetMapping("/hostel/allocations") public List<Map<String,Object>> allocations(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.hostelAllocations(a,institutionId);}
    @PostMapping("/hostel/leaves") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> createHostelLeave(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createHostelLeave(a,institutionId,b);}
    @GetMapping("/hostel/leaves") public List<Map<String,Object>> hostelLeaves(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestParam(required=false) Long studentId,@RequestParam(required=false) String status){return service.hostelLeaves(a,institutionId,studentId,status);}
    @PostMapping("/hostel/leaves/{leaveId}/{action:review|checkout|checkin}") public Map<String,Object> hostelLeaveAction(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long leaveId,@PathVariable String action,@RequestBody(required=false) Map<String,Object>b){return service.hostelLeaveAction(a,institutionId,leaveId,action,b==null?Map.of():b);}

    @PostMapping("/transport/routes") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> route(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createRoute(a,institutionId,b);}
    @PostMapping("/transport/routes/{routeId}/vehicles") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> vehicle(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long routeId,@RequestBody Map<String,Object>b){return service.createVehicle(a,institutionId,routeId,b);}
    @PostMapping("/transport/routes/{routeId}/students/{studentId}") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> assign(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long routeId,@PathVariable long studentId,@RequestBody Map<String,Object>b){return service.assignTransport(a,institutionId,routeId,studentId,b);}
    @GetMapping("/transport/routes") public List<Map<String,Object>> routes(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.routes(a,institutionId);}
    @PatchMapping("/transport/routes/{routeId}/schoolbus-link") public Map<String,Object> linkSchoolBus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long routeId,@RequestBody Map<String,Object>b){return service.linkTransportToSchoolBus(a,institutionId,routeId,b);}
    @GetMapping("/students/{studentId}/transport") public List<Map<String,Object>> studentTransport(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId){return service.transportAssignments(a,institutionId,studentId);}
    @PostMapping("/transport/vehicles/{vehicleId}/locations") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> location(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long vehicleId,@RequestBody Map<String,Object>b){return service.updateLocation(a,institutionId,vehicleId,b);}
    @GetMapping("/transport/vehicles/{vehicleId}/location") public Map<String,Object> latestLocation(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long vehicleId){return service.latestLocation(a,institutionId,vehicleId);}
    @PostMapping("/transport/routes/{routeId}/stops") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> addStop(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long routeId,@RequestBody Map<String,Object>b){return service.addTransportStop(a,institutionId,routeId,b);}
    @GetMapping("/transport/routes/{routeId}/stops") public List<Map<String,Object>> stops(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long routeId){return service.transportStops(a,institutionId,routeId);}
    @GetMapping("/students/{studentId}/transport-qr") public Map<String,Object> studentTransportQr(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId){return service.studentTransportQr(a,institutionId,studentId);}
    @PostMapping("/transport/vehicles/{vehicleId}/boarding") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> recordBoarding(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long vehicleId,@RequestBody Map<String,Object>b){return service.recordBoardingEvent(a,institutionId,vehicleId,b);}
    @GetMapping("/transport/boarding-logs") public List<Map<String,Object>> boardingLogs(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestParam(required=false) Long vehicleId,@RequestParam(required=false) Long studentId){return service.boardingLogs(a,institutionId,vehicleId,studentId);}

    @PostMapping("/visitors") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> visitor(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.issueVisitor(a,institutionId,b);}
    @PostMapping("/visitors/{visitorId}/check-in") public Map<String,Object> checkIn(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long visitorId){return service.visitorCheck(a,institutionId,visitorId,"IN");}
    @PostMapping("/visitors/{visitorId}/check-out") public Map<String,Object> checkOut(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long visitorId){return service.visitorCheck(a,institutionId,visitorId,"OUT");}

    @PostMapping("/inventory/items") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> inventoryItem(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createInventory(a,institutionId,b);}
    @PostMapping("/inventory/items/{itemId}/movements") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> movement(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long itemId,@RequestBody Map<String,Object>b){return service.inventoryMovement(a,institutionId,itemId,b);}
    @GetMapping("/inventory/branches/{branchId}/items") public List<Map<String,Object>> inventory(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long branchId){return service.inventory(a,institutionId,branchId);}

    @PostMapping("/canteen/items") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> canteenItem(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createCanteenItem(a,institutionId,b);}
    @GetMapping("/canteen/items") public List<Map<String,Object>> canteenItems(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.canteenItems(a,institutionId);}
    @PostMapping("/students/{studentId}/canteen-orders") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> canteenOrder(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody List<Map<String,Object>>b){return service.placeCanteenCheckout(a,institutionId,studentId,b);}
    @PatchMapping("/canteen-orders/{orderId}") public Map<String,Object> canteenOrderStatus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long orderId,@RequestBody Map<String,Object>b){return service.updateCanteenOrderWithPaymentRules(a,institutionId,orderId,String.valueOf(b.get("status")));}
    @GetMapping("/canteen-orders") public List<Map<String,Object>> canteenOrders(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.canteenOrders(a,institutionId);}

    @PostMapping("/devices") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> device(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.registerDevice(a,institutionId,b);}
    @PostMapping("/students/{studentId}/device-credentials") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> credential(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long studentId,@RequestBody Map<String,Object>b){return service.registerCredential(a,institutionId,studentId,b);}
    @PostMapping("/device-events") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> ingest(@PathVariable long institutionId,@RequestHeader("X-Education-Device") String device,@RequestHeader("X-Education-Secret") String secret,@RequestBody Map<String,Object>b){return service.ingestDeviceEvent(institutionId,device,secret,b);}

    @PutMapping("/staff/{userId}/compensation") public Map<String,Object> compensation(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long userId,@RequestBody Map<String,Object>b){return service.setCompensation(a,institutionId,userId,b);}
    @PostMapping("/payroll-runs") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> payroll(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createPayroll(a,institutionId,b);}
    @PostMapping("/payroll-runs/{runId}/{action}") public Map<String,Object> payrollAction(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long runId,@PathVariable String action,@RequestBody(required=false) Map<String,Object>b){return service.payrollActionWithReference(a,institutionId,runId,action.toUpperCase(),b==null?Map.of():b);}
    @GetMapping("/payroll-runs") public List<Map<String,Object>> payrollRuns(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId){return service.payrollRuns(a,institutionId);}
    @GetMapping("/payroll-runs/{runId}/lines") public List<Map<String,Object>> payrollLines(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long runId){return service.payrollLines(a,institutionId,runId);}
    @GetMapping(value="/payroll-runs/{runId}/lines/{lineId}/pdf", produces=org.springframework.http.MediaType.APPLICATION_PDF_VALUE)
    public org.springframework.http.ResponseEntity<byte[]> payslipPdf(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long runId,@PathVariable long lineId){
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"payslip-"+runId+"-"+lineId+".pdf\"")
                .body(service.payslipPdf(a,institutionId,runId,lineId));
    }
}
