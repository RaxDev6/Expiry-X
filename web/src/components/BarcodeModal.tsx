import { useEffect, useRef, useState } from "react";

interface BarcodeModalProps {
  onClose: () => void;
  onDetected: (barcode: string) => void;
}

export function BarcodeModal({ onClose, onDetected }: BarcodeModalProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [manual, setManual] = useState("");
  const [cameraError, setCameraError] = useState<string | null>(null);

  useEffect(() => {
    let stream: MediaStream | null = null;
    let rafId = 0;
    let stopped = false;

    const start = async () => {
      try {
        if (!navigator.mediaDevices?.getUserMedia) {
          setCameraError("Camera access is not available in this browser. Enter a barcode manually.");
          return;
        }
        stream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: "environment" }
        });
        if (stopped || !videoRef.current) return;
        videoRef.current.srcObject = stream;
        await videoRef.current.play();

        const DetectorCtor = (window as unknown as {
          BarcodeDetector?: new (opts: { formats: string[] }) => {
            detect: (el: HTMLVideoElement) => Promise<Array<{ rawValue?: string }>>;
          };
        }).BarcodeDetector;

        if (!DetectorCtor) {
          setCameraError("Live barcode detection is unavailable in this browser. Enter the code below.");
          return;
        }

        const detector = new DetectorCtor({
          formats: ["ean_13", "ean_8", "upc_a", "upc_e", "code_128", "qr_code"]
        });

        const tick = async () => {
          if (stopped || !videoRef.current) return;
          try {
            const codes = await detector.detect(videoRef.current);
            const value = codes[0]?.rawValue;
            if (value) {
              onDetected(value);
              return;
            }
          } catch {
            // keep scanning
          }
          rafId = requestAnimationFrame(tick);
        };
        rafId = requestAnimationFrame(tick);
      } catch {
        setCameraError("Camera permission denied. Enter the barcode manually below.");
      }
    };

    void start();

    return () => {
      stopped = true;
      if (rafId) cancelAnimationFrame(rafId);
      stream?.getTracks().forEach((t) => t.stop());
    };
  }, [onDetected]);

  return (
    <div
      style={{
        position: "fixed",
        inset: 0,
        background: "rgba(0,0,0,0.5)",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        padding: 16,
        zIndex: 50
      }}
    >
      <div className="card stack" style={{ width: "100%", maxWidth: 440 }}>
        <div className="row between">
          <strong>Scan barcode</strong>
          <button className="btn btn-secondary" onClick={onClose} style={{ height: 34 }}>
            Close
          </button>
        </div>
        <video
          ref={videoRef}
          muted
          playsInline
          style={{
            width: "100%",
            height: 220,
            objectFit: "cover",
            borderRadius: 10,
            background: "var(--surface-variant)"
          }}
        />
        {cameraError && <div className="muted">{cameraError}</div>}
        <form
          className="row"
          onSubmit={(e) => {
            e.preventDefault();
            if (manual.trim()) onDetected(manual.trim());
          }}
        >
          <input
            className="input"
            style={{ flex: 1 }}
            value={manual}
            onChange={(e) => setManual(e.target.value)}
            placeholder="Or enter barcode manually"
          />
          <button className="btn btn-primary" type="submit">
            Lookup
          </button>
        </form>
      </div>
    </div>
  );
}
