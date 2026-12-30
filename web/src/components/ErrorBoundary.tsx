import { Component, type ErrorInfo, type ReactNode } from "react";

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
        <div className="container" style={{ maxWidth: 540, paddingTop: 64 }}>
          <div className="empty-state">
            <h3>Something went wrong</h3>
            <p>{this.state.message}</p>
            <button
              className="btn btn-primary"
              onClick={() => window.location.reload()}
            >
              Reload page
            </button>
          </div>
        </div>
      );
    }
    return this.props.children;
  }
}
