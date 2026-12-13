import Foundation
import Network

/// Tiny embedded HTTP server on 127.0.0.1 that serves the generated .mobileconfig
/// with Content-Type: application/x-apple-aspen-config so Safari opens iOS's native
/// "Profile Downloaded" installer in 1 tap (works with free 7-day Sideloadly Apple IDs!).
final class LocalProfileServer {
    private var listener: NWListener?
    private let queue = DispatchQueue(label: "dev.linktune.profile-server")
    private var profileData = Data()

    func startAndServe(xml: String, completion: @escaping (URL?) -> Void) {
        stop()
        self.profileData = Data(xml.utf8)

        do {
            let params = NWParameters.tcp
            params.requiredLocalEndpoint = NWEndpoint.hostPort(host: .ipv4(.loopback), port: .any)
            let newListener = try NWListener(using: params)
            self.listener = newListener

            newListener.stateUpdateHandler = { [weak self, weak newListener] state in
                switch state {
                case .ready:
                    if let port = newListener?.port?.rawValue {
                        let url = URL(string: "http://127.0.0.1:\(port)/LinkTune-DNS.mobileconfig")
                        DispatchQueue.main.async { completion(url) }
                    } else {
                        DispatchQueue.main.async { completion(nil) }
                    }
                case .failed:
                    self?.stop()
                    DispatchQueue.main.async { completion(nil) }
                default:
                    break
                }
            }

            newListener.newConnectionHandler = { [weak self] conn in
                self?.handleConnection(conn)
            }
            newListener.start(queue: queue)
            queue.asyncAfter(deadline: .now() + 60) { [weak newListener] in newListener?.cancel() }
        } catch {
            DispatchQueue.main.async { completion(nil) }
        }
    }

    private func handleConnection(_ conn: NWConnection) {
        conn.start(queue: queue)
        conn.receive(minimumIncompleteLength: 1, maximumLength: 4096) { [weak self] _, _, _, _ in
            guard let self else {
                conn.cancel()
                return
            }
            let body = self.profileData
            let header =
                "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/x-apple-aspen-config\r\n" +
                "Content-Disposition: attachment; filename=\"LinkTune-DNS.mobileconfig\"\r\n" +
                "Content-Length: \(body.count)\r\n" +
                "Connection: close\r\n\r\n"
            var response = Data(header.utf8)
            response.append(body)
            conn.send(content: response, completion: .contentProcessed { _ in
                conn.cancel()
            })
        }
    }

    func stop() {
        listener?.cancel()
        listener = nil
    }
}
