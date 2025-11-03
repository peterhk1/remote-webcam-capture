# Remote Webcam Capture
A simple experimental web service that can remotely trigger image capture using smartphone’s camera and immediately return the captured photo over wifi.
The smartphone side consists only of a simple web page and javascript and runs entirely in the browser, allowing for easy modifications.

It's useful for various experiments with computer vision, timelapses of 3d prints etc.

Another advantage is that everything happens only in memory, so the phone doesn't need to have free storage space.

### Usage
Start the service, open the https://yourIP/webcam/ and press "Start". Using curl or some other tool, call http://yourIP/capture?deviceId=webcam1 to download the stream (application/octet-stream). To make writing scripts simpler, /capture can be called with both http and https.

### How it works
1. We open the webpage at /webcam/ (e.g. https://localhost:8443/webcam/) and press "Start" to open the camera. Optionally we can use /webcam/?deviceId=somename if we've multiple devices.
1. The javascript on the page uses EventSource to subsribe to SSE event stream, awaiting the capture event.
1. Using any tool (e.g., curl), we can call /capture?deviceId=webcam1
1. The js receives "capture" event and snaps a photo.
1. The page then uploads the photo to the server's /upload endpoint.
1. The server immediatelly forwards the data stream containing the image to the original capture call. The server doesn't store any data, so it doesn't need any dedicated storage either.

### Notes
- The browser's camera API (the Media Capture and Streams API) is restricted to https connections.
As it turns out, we can use a self-signed security certificate, but this will result in the browser displaying the well known "not trusted" warning.
- For now, there aren't any security features (like login). The service is meant to be used at a trusted local network.
- If you use the same deviceId with 2 devices, they'll start constantly reconnecting, so don't do that.
