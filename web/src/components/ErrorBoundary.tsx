import { Component, type ErrorInfo, type ReactNode } from "react";
import { IconError } from "./Icons";

interface Props {
  children: ReactNode;
}

interface State {
  hasError: boolean;
  message: string;
}

export class ErrorBoundary extends Component<Props, State> {
  state: State = { hasError: false, message: "" };

  static getDerivedStateFromError(error: Error): State {
    return { hasError: true, message: error.message || "Unexpected rendering error" };
  }

  componentDidCatch(_error: Error, _info: ErrorInfo) {
    // Intentionally omit PII/state dumps from console logs.
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="app-content" style={{ maxWidth: 480, paddingTop: 64 }}>
          <div className="state-view">
            <div className="state-icon error">
              <IconError size={40} />
            </div>
            <h3 className="type-title-medium">Something went wrong</h3>
            <p className="state-subtitle">{this.state.message}</p>
            <div style={{ marginTop: 12 }}>
              <button
                className="btn-secondary"
                onClick={() => window.location.reload()}
              >
                Retry
              </button>
            </div>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}
