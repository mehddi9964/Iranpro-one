# Rust relay 0.6
Drop-in loopback replacement for 0.5. IPB2/3/4, existing token, same Nginx URL.
ACK scheduling includes jitter; flow-level idle timer avoids dropping active upload-only or download-only sessions due to an idle direction. A stalled ACK fails the flow after 30 seconds; **no mid-flow retransmission or seamless lane replacement**. Capacity and destination checks remain. Health check and rollback preserve 0.5 or Python.
