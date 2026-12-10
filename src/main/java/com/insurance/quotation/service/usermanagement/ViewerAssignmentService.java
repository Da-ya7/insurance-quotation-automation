
package com.insurance.quotation.service.usermanagement;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.UserRole;
import com.insurance.quotation.repository.QuotationRequestRepository;
import com.insurance.quotation.repository.UserRepository;

@Service
public class ViewerAssignmentService {

    private final UserRepository userRepository;
    private final QuotationRequestRepository requestRepository;

    public ViewerAssignmentService(
            UserRepository userRepository,
            QuotationRequestRepository requestRepository) {

        this.userRepository = userRepository;
        this.requestRepository = requestRepository;
    }

    /**
     * Find the active Main Viewer.
     * Main Viewer has no createdBy user.
     * If multiple accounts exist, choose the lowest user ID.
     */
    private User getMainViewer() {

        return userRepository.findByRoleAndIsActiveTrue(UserRole.VIEWER)
                .stream()
                .filter(viewer -> viewer.getCreatedBy() == null)
                .min(Comparator.comparing(User::getId))
                .orElseThrow(() -> new IllegalStateException(
                        "No active Main Viewer account is available."));
    }

    /**
     * Assign new quotation requests to the active Viewer subaccount
     * with the fewest total assigned quotation requests.
     *
     * Includes all requests regardless of their status.
     *
     * If workloads are equal, the Viewer with the lowest user ID wins.
     */
    @Transactional(readOnly = true)
    public User getLeastLoadedViewer() {

        User mainViewer = getMainViewer();

        List<User> viewers =
                userRepository.findByCreatedBy_IdAndRoleAndIsActiveTrue(
                        mainViewer.getId(),
                        UserRole.VIEWER
                );

        if (viewers.isEmpty()) {
            throw new IllegalStateException(
                    "No active Viewer subaccounts are available. "
                    + "Please create Viewer User 1 and Viewer User 2.");
        }

        return viewers.stream()
                .min(
                        Comparator
                                .comparingLong(
                                        (User viewer) ->
                                                requestRepository.countByAssignedTo_Id(
                                                        viewer.getId())
                                )
                                .thenComparing(User::getId)
                )
                .orElseThrow(() -> new IllegalStateException(
                        "Unable to assign a Viewer."));
    }

    /**
     * Assign a Viewer only when the quotation request
     * does not already have an assigned Viewer.
     *
     * Existing assignments are never overwritten.
     */
    public void assignViewer(QuotationRequest request) {

        if (request == null) {
            throw new IllegalArgumentException(
                    "Quotation request cannot be null.");
        }

        if (request.getAssignedTo() != null) {
            return;
        }

        request.setAssignedTo(getLeastLoadedViewer());
    }
}
