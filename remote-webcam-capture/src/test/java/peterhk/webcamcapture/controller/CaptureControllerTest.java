package peterhk.webcamcapture.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import peterhk.webcamcapture.controller.CaptureController;
import peterhk.webcamcapture.service.CaptureService;

@WebMvcTest(CaptureController.class)
class CaptureControllerTest {

	@MockitoBean
	CaptureService webcamService;
	
	@Autowired
	private MockMvc mockMvc;
	
	@Test
	void index() throws Exception {
		mockMvc.perform(get("/webcam/"))
			.andExpect(status().is(HttpStatus.OK.value()));
	}
	
}
