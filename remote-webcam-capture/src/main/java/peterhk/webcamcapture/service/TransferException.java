package peterhk.webcamcapture.service;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class TransferException extends RuntimeException {
	public enum Code {
		SESSION_NOT_FOUND,
		TOKEN_NOT_SET,
		TOO_MANY_REQUESTS,
		CONNECTION_ERROR,
		TIMEOUT,
	}

	private Code code;

	public TransferException(Code code, String msg) {
		super(msg);
		this.code = code;
	}
	
	public TransferException(Code code, String msg, Throwable t) {
		super(msg, t);
		this.code = code;
	}
}