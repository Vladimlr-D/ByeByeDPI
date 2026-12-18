# R11: order of local-control observations

Diagnostic follow-up to 1895, not a change to the control decision. The client
and the receiver are on different TCP legs of the local exchange. Comparing
their socket addresses as if they were opposite ends of one TCP connection
cannot attribute the rejected data to a sender.

Only a complete, rejected HTTP exchange can export a read-order category. The
same monotonic clock records the completed read, the mark just before the
client invokes write, and the mark after write returns. The archive contains
only the resulting category:

- BEFORE_WRITE_START_MARK: the receiver had already read the complete rejected
  message before the client reached its write call for this attempt. That
  content cannot be the result of that write.
- AFTER_WRITE_RETURN_MARK: the read completed after the write return marker.
  This is chronology, not attribution. Data may have arrived earlier.
- ORDER_UNRESOLVED: the observations overlap, coincide, or cannot be ordered
  cleanly. WRITE_START_NOT_OBSERVED similarly does not prove a write never ran.

Raw timestamps, socket identifiers, ports, request contents, and witness
values are not exported. The final JSON and readable archive summary use the
same selected checkpoint evidence. The readiness check, retries, accepted
evidence, scoring, and network behavior do not use this field. Do not mark the
OnePlus defect fixed without a verified end-to-end result.
